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
