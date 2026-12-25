package cn.m4gic7.miniagent.examples;

import cn.m4gic7.miniagent.core.context.RuntimeContext;
import cn.m4gic7.miniagent.core.message.Msg;
import cn.m4gic7.miniagent.harness.HarnessAgent;
import java.nio.file.Path;
import java.util.Map;

public class HarnessExample {
    public static void main(String[] args) throws Exception {
        // 从 IDE 或 Maven 的 classes 目录读取随示例提供的工作区。
        Path workspace = Path.of(HarnessExample.class.getResource("/workspace").toURI());
        try (var agent = HarnessAgent.builder()
                .workspace(workspace)
                .model(DemoModels.callTool("load_skill", Map.of("name", "release-notes")))
                .build()) {
            var reply = agent.callBlocking(Msg.user("如何编写发布说明？"), new RuntimeContext("demo", "release"));
            System.out.println(reply.getTextContent());
        }
    }
}
