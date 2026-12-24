# MiniAgent

## 在 Core 中接入本地 Skill

在 `skills/release-notes/SKILL.md` 中放入 YAML 元数据和 Markdown 指令：

```markdown
---
name: release-notes
description: 根据变更记录生成发布说明
---
按版本和变更类型组织发布说明，区分新增、修复和不兼容变更。
```

用同一个技能目录向工具集注册加载工具，并将目录作为中间件接入 Agent：

```java
SkillCatalog skills = SkillCatalog.fromDirectory(Path.of("skills"));
Toolkit toolkit = new Toolkit();
skills.registerTools(toolkit);

ReActAgent agent = ReActAgent.builder()
        .model(model)
        .toolkit(toolkit)
        .middleware(skills)
        .build();
```

Core 在初始化时读取目录快照，只把名称和描述加入系统提示。模型调用 `load_skill` 并传入技能名称后，才会收到对应正文；正文作为普通工具结果保留在成功轮次的会话历史中。启动时只扫描根目录的直接子目录，文件变更后需要重新加载目录并接入 Agent。请只配置可信目录；此功能不执行脚本，也不读取技能目录中的其他附件。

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

`McpToolClient` 位于 `cn.m4gic7.core.tool.mcp`。注册时拉取工具列表；前缀只影响模型看到的名称，不改变服务端工具名。请在 Agent 使用期间保持连接打开。工具调用只转发模型提供的工具参数，不发送 MiniAgent 的用户或会话标识。

当前支持文本和结构化 JSON 工具结果，不支持把图片或音频传给模型。暂不支持 HTTP、MCP 资源和提示模板。
