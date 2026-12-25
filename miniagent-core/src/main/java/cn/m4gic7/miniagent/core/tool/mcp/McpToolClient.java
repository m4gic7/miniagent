package cn.m4gic7.miniagent.core.tool.mcp;

import cn.m4gic7.miniagent.core.tool.Toolkit;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.ServerParameters;
import io.modelcontextprotocol.client.transport.StdioClientTransport;
import io.modelcontextprotocol.json.jackson2.JacksonMcpJsonMapper;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** 由应用持有的 MCP 连接。注册和调用是同步操作。 */
public final class McpToolClient implements AutoCloseable {
    /** 已完成握手的同步 MCP 客户端，负责发现工具、执行调用和关闭连接。 */
    private final McpSyncClient client;

    private McpToolClient(McpSyncClient client) {
        this.client = client;
    }

    /** 启动应用配置的可信程序并完成握手，参数直接传给进程，不经过 shell。 */
    public static McpToolClient connectStdio(String command, String... args) {
        var parameters = ServerParameters.builder(command).args(args).build();
        var transport = new StdioClientTransport(parameters, new JacksonMcpJsonMapper(new ObjectMapper()));
        var client = McpClient.sync(transport)
                .initializationTimeout(Duration.ofSeconds(10))
                .requestTimeout(Duration.ofSeconds(30))
                .build();
        try {
            client.initialize();
            return new McpToolClient(client);
        } catch (RuntimeException failure) {
            try {
                client.close();
            } catch (RuntimeException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    /** 在开始推理前注册工具。前缀只影响模型看到的名称，可传空字符串。 */
    public void registerTools(Toolkit toolkit, String prefix) {
        Objects.requireNonNull(toolkit, "toolkit");
        Objects.requireNonNull(prefix, "prefix");
        List<McpTool> tools = new ArrayList<>();
        Set<String> seenCursors = new HashSet<>();
        var page = client.listTools();
        while (true) {
            for (var tool : page.tools()) {
                tools.add(new McpTool(client, prefix, tool));
            }
            String cursor = page.nextCursor();
            if (cursor == null) break;
            if (!seenCursors.add(cursor)) {
                throw new IllegalStateException("MCP Server 返回了重复的工具分页游标");
            }
            page = client.listTools(cursor);
        }
        toolkit.registerAll(tools);
    }

    /** 在 Agent 不再调用这些工具时关闭连接及子进程。 */
    @Override
    public void close() {
        client.close();
    }
}
