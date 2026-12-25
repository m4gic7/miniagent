package cn.m4gic7.miniagent.harness;

import cn.m4gic7.miniagent.core.agent.Agent;
import cn.m4gic7.miniagent.core.agent.ReActAgent;
import cn.m4gic7.miniagent.core.context.RuntimeContext;
import cn.m4gic7.miniagent.core.compress.CompressionPipeline;
import cn.m4gic7.miniagent.core.event.AgentEvent;
import cn.m4gic7.miniagent.core.message.Msg;
import cn.m4gic7.miniagent.core.model.ChatModel;
import cn.m4gic7.miniagent.core.skill.SkillCatalog;
import cn.m4gic7.miniagent.core.skill.SkillLoader;
import cn.m4gic7.miniagent.core.skill.SkillMiddleware;
import cn.m4gic7.miniagent.core.skill.SkillTools;
import cn.m4gic7.miniagent.core.tool.Toolkit;
import cn.m4gic7.miniagent.core.tool.mcp.McpToolClient;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** 装配可信工作区的技能和 MCP 工具；推理仍由 Core 执行。 */
public final class HarnessAgent implements Agent, AutoCloseable {
    /** 执行模型推理、工具调用和会话管理的核心 Agent。 */
    private final ReActAgent reactAgent;
    /** 本实例启动的 MCP 连接，关闭 Harness 时统一释放。 */
    private final List<McpToolClient> clients;
    /** 关闭标记，供其他线程在订阅时检查实例是否仍可用。 */
    private volatile boolean closed;

    private HarnessAgent(ReActAgent reactAgent, List<McpToolClient> clients) {
        this.reactAgent = reactAgent;
        this.clients = List.copyOf(clients);
    }

    public static Builder builder() { return new Builder(); }

    @Override
    public Mono<Msg> call(Msg input, RuntimeContext context) {
        return Mono.defer(() -> closed ? Mono.error(closedError()) : reactAgent.call(input, context));
    }

    @Override
    public Flux<AgentEvent> streamEvents(Msg input, RuntimeContext context) {
        return Flux.defer(() -> closed ? Flux.error(closedError()) : reactAgent.streamEvents(input, context));
    }

    private static IllegalStateException closedError() {
        return new IllegalStateException("HarnessAgent 已关闭");
    }

    /** 结束所有调用后关闭 Agent；不应和正在执行的调用并发。 */
    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        RuntimeException failure = closeClients(clients, null);
        if (failure != null) throw failure;
    }

    private static RuntimeException closeClients(List<McpToolClient> clients, RuntimeException failure) {
        for (var client : clients.reversed()) {
            try {
                client.close();
            } catch (RuntimeException cleanup) {
                if (failure == null) failure = cleanup;
                else if (failure != cleanup) failure.addSuppressed(cleanup);
            }
        }
        return failure;
    }

    public static final class Builder {
        private static final class Server {
            /** 注册工具时添加的名称前缀，调用远端工具时仍使用原名。 */
            private final String prefix;
            /** 启动本地 MCP 服务的可执行文件名或路径。 */
            private final String command;
            /** 按原顺序传给服务进程的命令行参数，不含命令本身。 */
            private final List<String> args;

            private Server(String prefix, String command, List<String> args) {
                this.prefix = prefix;
                this.command = command;
                this.args = args;
            }
        }
        /** 待启动的 MCP 服务配置，构建时按添加顺序连接。 */
        private final List<Server> servers = new ArrayList<>();
        /** 交给核心 Agent 执行推理的模型。 */
        private ChatModel model;
        /** 可信工作区根目录，构建时从其 skills 子目录发现技能。 */
        private Path workspace;
        /** 每次推理使用的系统指令，未设置时不额外添加指令。 */
        private String systemPrompt;
        /** 传给核心 Agent 的自定义压缩管道，未指定时由核心选择默认管道。 */
        private CompressionPipeline compression;
        /** 是否显式关闭上下文压缩和本地输入预算检查。 */
        private boolean compressionDisabled;

        private Builder() {}

        public Builder model(ChatModel model) {
            this.model = Objects.requireNonNull(model, "model");
            return this;
        }

        /** 替换默认压缩管道；在关闭后调用可重新启用压缩。 */
        public Builder compression(CompressionPipeline compression) {
            this.compression = Objects.requireNonNull(compression, "compression");
            compressionDisabled = false;
            return this;
        }

        /** 关闭默认或自定义压缩，不再执行本地窗口检查。 */
        public Builder disableCompression() {
            compression = null;
            compressionDisabled = true;
            return this;
        }

        public Builder workspace(Path workspace) {
            this.workspace = Objects.requireNonNull(workspace, "workspace");
            return this;
        }

        public Builder systemPrompt(String systemPrompt) {
            this.systemPrompt = systemPrompt;
            return this;
        }

        /** 配置由应用信任的本地 MCP 命令，不通过模型或技能正文生成命令。 */
        public Builder mcpStdio(String prefix, String command, String... args) {
            Objects.requireNonNull(prefix, "prefix");
            if (command == null || command.isBlank()) throw new IllegalArgumentException("MCP 命令不能为空");
            servers.add(new Server(prefix, command, List.of(args)));
            return this;
        }

        /** 同步扫描技能、启动和注册 MCP；部分启动失败时关闭已建立的连接。 */
        public HarnessAgent build() throws IOException {
            Objects.requireNonNull(model, "model");
            Path root = Objects.requireNonNull(workspace, "workspace").toRealPath();
            if (!Files.isDirectory(root)) throw new IOException("工作区必须是目录：" + root);
            Toolkit toolkit = new Toolkit();
            ReActAgent.Builder agent = ReActAgent.builder().model(model).toolkit(toolkit).systemPrompt(systemPrompt);
            // 未显式设置时沿用 Core 默认管道，避免同一请求重复压缩。
            if (compressionDisabled) agent.disableCompression();
            else if (compression != null) agent.compression(compression);
            Path skills = root.resolve("skills");
            if (!Files.notExists(skills, LinkOption.NOFOLLOW_LINKS)) {
                if (!Files.isDirectory(skills, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("skills 必须是工作区中的真实目录：" + skills);
                }
                SkillCatalog catalog = SkillLoader.load(skills);
                new SkillTools(catalog).registerTo(toolkit);
                agent.middleware(new SkillMiddleware(catalog));
            }
            List<McpToolClient> clients = new ArrayList<>();
            try {
                for (Server server : servers) {
                    var client = McpToolClient.connectStdio(server.command, server.args.toArray(String[]::new));
                    clients.add(client);
                    client.registerTools(toolkit, server.prefix);
                }
                return new HarnessAgent(agent.build(), clients);
            } catch (RuntimeException failure) {
                throw closeClients(clients, failure);
            }
        }
    }
}
