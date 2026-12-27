package org.sjtu.se.bookstore.assistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ToolSchemasTest {

    @Test
    void exposesTwoTypedFunctionSchemas() {
        JsonNode schemas = new ToolSchemas(new ObjectMapper()).get();

        assertThat(schemas.size()).isEqualTo(2);
        assertThat(schemas.get(0).path("function").path("name").asText()).isEqualTo("check_inventory");
        assertThat(schemas.get(1).path("function").path("name").asText()).isEqualTo("get_competitor_price");
        for (JsonNode schema : schemas) {
            JsonNode function = schema.path("function");
            assertThat(function.path("description").asText()).isNotBlank();
            assertThat(function.path("parameters").path("type").asText()).isEqualTo("object");
            assertThat(function.path("parameters").path("properties").path("isbn").path("type").asText())
                    .isEqualTo("string");
            assertThat(function.path("parameters").path("required").toString()).contains("isbn");
        }
    }
}
