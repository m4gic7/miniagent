# MiniAgent

MiniAgent 是基于 Java 21 的轻量级 Agent 框架。三个 Maven 模块共用 `cn.m4gic7` 作为 groupId。

| 模块 | 用途 |
| --- | --- |
| `miniagent-core` | 直接构建 ReActAgent，配置模型、工具、中间件、会话状态和压缩策略 |
| `miniagent-harness` | 按工作区装配 Skill，管理 MCP 连接，委托 Core 执行推理 |
| `miniagent-examples` | 运行本地示例和可选的 DeepSeek 联调测试 |

## 快速开始

使用 JDK 21 和 Maven 3.9，在项目根目录执行以下命令。首次构建需要下载 Maven 依赖。

```bash
mvn clean install
mvn -q -pl miniagent-examples org.codehaus.mojo:exec-maven-plugin:3.5.0:java \
  -Dexec.mainClass=cn.m4gic7.miniagent.examples.QuickStartExample
```

替换命令末尾的类名即可切换示例，也可以在 IDE 中直接运行以下入口。三个示例均使用本地模拟模型，无需 API Key。

- [QuickStartExample](miniagent-examples/src/main/java/cn/m4gic7/miniagent/examples/QuickStartExample.java) 演示如何构建 Agent 并发送第一条消息。
- [ToolCallExample](miniagent-examples/src/main/java/cn/m4gic7/miniagent/examples/ToolCallExample.java) 注册 Java 注解工具并查询示例订单。
- [HarnessExample](miniagent-examples/src/main/java/cn/m4gic7/miniagent/examples/HarnessExample.java) 通过 Harness 加载 [示例工作区](miniagent-examples/src/main/resources/workspace) 中的发布说明技能。

仅运行测试可用 `mvn test`。真实 DeepSeek 联调仅在设置了 `DEEPSEEK_API_KEY` 并指定 `-Ddeepseek.live=true` 时运行，会产生 API 调用费用。

## 从旧版迁移

Java 包统一使用 `cn.m4gic7.miniagent` 前缀。请从 `cn.m4gic7.miniagent.core.context` 导入 `RuntimeContext`。若原来直接调用 `context.loadOrCreateState(store)`，请改用 `store.loadOrCreate(context.getUserId(), context.getSessionId())`。Harness 的 Maven 坐标已更新为 `cn.m4gic7:miniagent-harness`，原测试模块现名为 `miniagent-examples`。

## 在 Core 中接入本地 Skill

在 `skills/release-notes/SKILL.md` 中放入 YAML 元数据和 Markdown 指令：

```markdown
---
name: release-notes
description: 根据变更记录生成发布说明
---
按版本和变更类型组织发布说明，区分新增、修复和不兼容变更。
```

用 `SkillLoader` 读取目录。将同一份 `SkillCatalog` 快照交给 `SkillTools` 注册工具，再由 `SkillMiddleware` 向模型展示可用技能。

```java
SkillCatalog skills = SkillLoader.load(Path.of("skills"));
Toolkit toolkit = new Toolkit();
new SkillTools(skills).registerTo(toolkit);

ReActAgent agent = ReActAgent.builder()
        .model(model)
        .toolkit(toolkit)
        .middleware(new SkillMiddleware(skills))
        .build();
```

Core 在初始化时读取目录快照，只把名称和描述加入系统提示。模型调用 `load_skill` 并传入技能名称后，才会收到对应正文；正文作为普通工具结果保留在成功轮次的会话历史中。启动时只扫描根目录的直接子目录，文件变更后需要重新加载目录并接入 Agent。请只配置可信目录；可通过 `read_skill_resource` 按需读取技能 `references/` 下的 UTF-8 资料，不支持执行脚本或读取其他附件。

## 在 Core 中配置多级上下文压缩

`cn.m4gic7.miniagent.core.compress` 提供 `CompressionPipeline`，内置算法在其 `strategy` 子包下。`ReActAgent` 和 `HarnessAgent` 默认启用压缩，达到窗口的 85% 或超过输入上限时，先清理旧工具输出，再按需裁剪完整历史轮次，目标为窗口的 50%。默认不调用摘要模型，也不改写存储的历史。

默认管道使用 `ChatModel.getContextWindowSize()`，返回 0 时按 128,000 Token 估算。这个兜底值不是服务商保证的上限。使用 OpenAI 兼容接口时，可在 `OpenAiChatModel.builder()` 上通过 `.contextWindowSize(32_768)` 指定实际窗口。两种 Agent 均可用 `.disableCompression()` 关闭本地压缩和预算检查，或用 `.compression(...)` 替换整条管道（包括窗口大小），最后一次设置生效。例如：

```java
CompressionPipeline compression = CompressionPipeline.builder()
        .contextWindow(128_000)
        .reservedTokens(8_000)
        .triggerRatio(0.85)
        .targetRatio(0.50)
        .add(new ToolResultPruneCompressor())
        .addIf(ctx -> ctx.excessTokens() > 10_000, new SummaryCompressor(summaryModel))
        .add(new SlidingWindowCompressor())
        .build();
ReActAgent agent = ReActAgent.builder().model(model).compression(compression).build();
```

每次主模型请求都独立计数，达到窗口的 85% 或超过输入上限时按注册顺序执行。只接受变小的候选，达到 50% 即停止。输入上限为窗口减去 `reservedTokens` 与生成参数 `maxTokens` 的较大值。未达目标但未超上限仍可发送；仍超限则报错。默认按消息和工具定义分项估算：文本每 3 个 UTF-8 字节约 1 Token，消息和工具调用、结果各加 12，工具定义各加 16。滑窗试算复用固定开销，发送前复核完整请求。自定义算法可用 `ctx.countTokens(candidate)` 试算；如需替换计数方式，可用 `.tokenCounter(request -> ...)` 替换为实际模型的计数器。

自定义 `ContextCompressor` 只返回替换 `ctx.history()` 的旧消息列表，无需重复添加系统提示和当前用户轮次。压缩不改写会话历史。摘要会把旧消息（可能含工具输出）单独发送给指定模型，不提供工具；请使用可信且窗口足够的模型。每次推理可能重复生成摘要。无效摘要跳过，模型调用异常直接传播。

## 接入 MCP 工具

`McpToolClient` 使用 `stdio` 连接应用配置的可信 MCP Server。以下示例假设服务以可执行 JAR 提供，并支持标准输入输出传输：

```java
Toolkit toolkit = new Toolkit();
try (var mcp = McpToolClient.connectStdio("java", "-jar", "./docs-mcp-server.jar")) {
    mcp.registerTools(toolkit, "docs_");
    var agent = ReActAgent.builder().model(model).toolkit(toolkit).build();
    var reply = agent.callBlocking(Msg.user("查一下项目的发布流程"), context);
}
```

`McpToolClient` 位于 `cn.m4gic7.miniagent.core.tool.mcp`。注册时拉取工具列表；前缀只影响模型看到的名称，不改变服务端工具名。请在 Agent 使用期间保持连接打开。工具调用只转发模型提供的工具参数，不发送 MiniAgent 的用户或会话标识。

当前支持文本和结构化 JSON 工具结果，不支持把图片或音频传给模型。暂不支持 HTTP、MCP 资源和提示模板。

## 使用 Harness 自动装配

应用可以通过 `cn.m4gic7.miniagent.harness.HarnessAgent` 一次性配置模型、可信工作区和 MCP Server，不再手工注册工具或挂 Skill 中间件：

```java
try (var agent = HarnessAgent.builder()
        .model(model)
        .workspace(Path.of("workspace"))
        .mcpStdio("docs_", "java", "-jar", "./docs-mcp-server.jar")
        .build()) {
    var reply = agent.callBlocking(Msg.user("查一下项目的发布流程"), context);
}
```

构建时扫描 `workspace/skills/*/SKILL.md`；没有 `skills` 目录也可以启动。模型先看到技能名称和描述，按需调用 `load_skill` 获得正文，再用 `read_skill_resource` 读取技能 `references/` 下的 UTF-8 资料。不会执行技能脚本。MCP 命令由应用配置，相对命令参数按应用进程的工作目录解析，不会切换到 Skill 工作区。等待调用结束后再关闭 Agent，Harness 会清理 MCP 连接。
