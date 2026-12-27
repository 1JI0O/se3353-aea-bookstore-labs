package org.sjtu.se.bookstore.assistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

@Component
public class ToolSchemas {

    private final ArrayNode schemas;

    public ToolSchemas(ObjectMapper json) {
        schemas = json.createArrayNode();
        schemas.add(function(json, "search_book_catalog",
                "在书店实时书目中根据书名、主题或 ISBN 查找可推荐的图书、价格和库存；不可编造不存在的书。",
                "书名、主题关键词或 ISBN，例如：微服务。尽量只传关键主题，不要传整句问题。"));
        schemas.add(function(json, "query_store_policy",
                "从书店的退换货与会员政策文档向量索引检索相关原文片段；回答政策问题前必须调用。",
                "具体的政策问题，例如：图书拆开塑封后能无理由退货吗？"));
    }

    private ObjectNode function(ObjectMapper json, String name, String description, String queryDescription) {
        ObjectNode property = json.createObjectNode().put("type", "string").put("description", queryDescription);
        ObjectNode parameters = json.createObjectNode();
        parameters.put("type", "object");
        parameters.set("properties", json.createObjectNode().set("query", property));
        parameters.putArray("required").add("query");
        parameters.put("additionalProperties", false);

        ObjectNode function = json.createObjectNode();
        function.put("name", name);
        function.put("description", description);
        function.set("parameters", parameters);

        ObjectNode tool = json.createObjectNode();
        tool.put("type", "function");
        tool.set("function", function);
        return tool;
    }

    public JsonNode get() {
        return schemas.deepCopy();
    }

    public JsonNode only(String functionName) {
        ArrayNode selected = schemas.arrayNode();
        for (JsonNode schema : schemas) {
            if (schema.path("function").path("name").asText().equals(functionName)) {
                selected.add(schema.deepCopy());
            }
        }
        return selected;
    }
}
