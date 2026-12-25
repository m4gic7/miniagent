package cn.m4gic7.miniagent.core.tool.mcp;

import cn.m4gic7.miniagent.core.tool.Tool;
import cn.m4gic7.miniagent.core.tool.ToolContext;
import cn.m4gic7.miniagent.core.tool.ToolSchema;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.spec.McpSchema;
import java.util.Map;
import java.util.stream.Collectors;

/** Adapts one MCP tool without sending application identity to the server. */
final class McpTool implements Tool<Object> {
    /** 与其他工具共享的同步 MCP 客户端，由所属连接管理其生命周期。 */
    private final McpSyncClient client;
    /** 服务端声明的工具原名，调用时不含本地注册前缀。 */
    private final String remoteName;
    /** 展示给模型的工具定义，名称包含注册时配置的前缀。 */
    private final ToolSchema schema;

    McpTool(McpSyncClient client, String prefix, McpSchema.Tool tool) {
        this.client = client;
        remoteName = tool.name();
        schema = new ToolSchema(prefix + remoteName,
                tool.description() == null ? "" : tool.description(), tool.inputSchema());
    }

    @Override
    public ToolSchema schema() {
        return schema;
    }

    @Override
    public Object execute(Map<String, Object> input, ToolContext context) throws Exception {
        McpSchema.CallToolResult result;
        try {
            result = client.callTool(McpSchema.CallToolRequest.builder()
                    .name(remoteName).arguments(input).build());
        } catch (RuntimeException e) {
            // The synchronous SDK can wrap a thread interruption in a runtime exception.
            if (e.getCause() instanceof InterruptedException interruption) throw interruption;
            throw e;
        }
        String text = result.content().stream()
                .filter(McpSchema.TextContent.class::isInstance)
                .map(McpSchema.TextContent.class::cast)
                .map(McpSchema.TextContent::text)
                .collect(Collectors.joining("\n"));
        if (Boolean.TRUE.equals(result.isError())) {
            throw new ExecutionFailure(text.isBlank() ? "MCP tool reported failure" : text);
        }
        if (result.structuredContent() != null) return result.structuredContent();
        if (text.isEmpty() && !result.content().isEmpty()) {
            throw new ExecutionFailure("MCP tool returned unsupported non-text content");
        }
        return text;
    }
}
