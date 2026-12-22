package com.proff.backend.review;

import com.proff.backend.review.dto.FindingCategory;
import com.proff.backend.review.dto.Severity;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@Component
public class ReviewResponseSchema {
    private final ObjectMapper objectMapper;

    public ReviewResponseSchema(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public JsonNode build() {
        var schema = objectMapper.createObjectNode();
        schema.put("type", "object");
        schema.put("additionalProperties", false);
        var properties = schema.putObject("properties");
        properties.putObject("summary").put("type", "string");
        var findings = properties.putObject("findings");
        findings.put("type", "array");
        findings.set("items", buildFindingSchema());
        schema.putArray("required").add("summary").add("findings");
        return schema;
    }

    private ObjectNode buildFindingSchema() {
        var schema = objectMapper.createObjectNode();
        schema.put("type", "object");
        schema.put("additionalProperties", false);
        var properties = schema.putObject("properties");
        properties.putObject("title").put("type", "string");
        properties.set("severity", buildEnumSchema(Severity.values()));
        properties.set("category", buildEnumSchema(FindingCategory.values()));
        var lineNumber = properties.putObject("lineNumber");
        lineNumber.putArray("type").add("integer").add("null");
        lineNumber.put("minimum", 1);
        properties.putObject("explanation").put("type", "string");
        properties.putObject("suggestedFix").put("type", "string");
        schema.putArray("required").add("title").add("severity").add("category")
                .add("lineNumber").add("explanation").add("suggestedFix");
        return schema;
    }

    private ObjectNode buildEnumSchema(Enum<?>[] values) {
        var schema = objectMapper.createObjectNode();
        schema.put("type", "string");
        var allowedValues = schema.putArray("enum");
        for (Enum<?> value : values) {
            allowedValues.add(value.name());
        }
        return schema;
    }
}
