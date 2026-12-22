package com.proff.backend.review;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;

import com.proff.backend.review.dto.FindingCategory;
import com.proff.backend.review.dto.ReviewFinding;
import com.proff.backend.review.dto.ReviewResponse;
import com.proff.backend.review.dto.Severity;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;

class ReviewResponseSchemaTest {
    private final JsonMapper mapper = JsonMapper.builder().build();
    private final ReviewResponseSchema builder = new ReviewResponseSchema(mapper);

    @Test
    void requiresExactlyTheRecordFieldsAtBothLevels() {
        var schema = builder.build();

        assertRequiredFields(schema, ReviewResponse.class);
        assertRequiredFields(schema.at("/properties/findings/items"), ReviewFinding.class);
    }

    @Test
    void allowsEmptyFindingsAndNullableOneBasedLineNumbers() {
        var schema = builder.build();
        var findings = schema.at("/properties/findings");
        var fields = findings.at("/items/properties");

        assertThat(schema.at("/properties/summary/type").asString()).isEqualTo("string");
        assertThat(findings.get("type").asString()).isEqualTo("array");
        assertThat(findings.has("minItems")).isFalse();
        assertThat(fields.get("lineNumber")).isEqualTo(mapper.readTree("""
                {"type":["integer","null"],"minimum":1}
                """));
        for (String field : new String[]{"title", "explanation", "suggestedFix"}) {
            assertThat(fields.get(field).get("type").asString()).isEqualTo("string");
        }
    }

    @Test
    void usesCurrentEnumNamesInDeclarationOrder() {
        var fields = builder.build().at("/properties/findings/items/properties");

        assertEnum(fields.get("severity"), Severity.values());
        assertEnum(fields.get("category"), FindingCategory.values());
    }

    @Test
    void buildsIndependentSchemas() {
        var first = builder.build();
        var second = builder.build();
        ((ObjectNode) first.at("/properties/summary")).put("type", "boolean");

        assertThat(second.at("/properties/summary/type").asString()).isEqualTo("string");
    }

    private void assertRequiredFields(JsonNode schema, Class<? extends Record> dto) {
        var fields = Arrays.stream(dto.getRecordComponents()).map(RecordComponent::getName).toList();
        assertThat(schema.get("type").asString()).isEqualTo("object");
        assertThat(schema.get("additionalProperties")).isEqualTo(mapper.readTree("false"));
        assertThat(schema.get("properties").propertyNames()).containsExactlyInAnyOrderElementsOf(fields);
        assertThat(schema.get("required")).isEqualTo(mapper.valueToTree(fields));
    }

    private void assertEnum(JsonNode schema, Enum<?>[] values) {
        var names = Arrays.stream(values).map(Enum::name).toList();
        assertThat(schema.get("type").asString()).isEqualTo("string");
        assertThat(schema.get("enum")).isEqualTo(mapper.valueToTree(names));
    }
}
