package org.sjtu.se.bookstore.assistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

@Component
public class ToolSchemas {

    private final ArrayNode schemas;

    public ToolSchemas(ObjectMapper objectMapper) {
        schemas = objectMapper.createArrayNode();
        schemas.add(function(
                objectMapper,
                "check_inventory",
                "按 ISBN 查询电子书城数据库中的实时库存。用户询问库存、余量、是否有货时必须调用。"
        ));
        schemas.add(function(
                objectMapper,
                "get_competitor_price",
                "按 ISBN 调用模拟竞争对手接口查询价格。用户询问别家、竞品或竞争对手价格时必须调用。"
        ));
    }

    private ObjectNode function(ObjectMapper objectMapper, String name, String description) {
        ObjectNode isbn = objectMapper.createObjectNode();
        isbn.put("type", "string");
        isbn.put("description", "10 位或 13 位 ISBN，可含连字符；不要传书名或其他文字。");
        isbn.put("pattern", "^[0-9\\- ]{10,17}$");

        ObjectNode properties = objectMapper.createObjectNode();
        properties.set("isbn", isbn);

        ObjectNode parameters = objectMapper.createObjectNode();
        parameters.put("type", "object");
        parameters.set("properties", properties);
        parameters.putArray("required").add("isbn");
        parameters.put("additionalProperties", false);

        ObjectNode function = objectMapper.createObjectNode();
        function.put("name", name);
        function.put("description", description);
        function.set("parameters", parameters);

        ObjectNode tool = objectMapper.createObjectNode();
        tool.put("type", "function");
        tool.set("function", function);
        return tool;
    }

    public JsonNode get() {
        return schemas.deepCopy();
    }
}
