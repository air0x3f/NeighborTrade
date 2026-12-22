package com.neighbortrade.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.junit.jupiter.api.Test;
import java.util.Locale;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties="springdoc.api-docs.enabled=true")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OpenApiExportIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping mappings;
    private JsonNode contract() throws Exception {
        return mapper.readTree(mvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
    }
    @Test void exportedContractCoversEveryImplementedApiMethodAndPath() throws Exception {
        var document=contract();assertThat(document.path("openapi").asText()).startsWith("3.0.");
        int count=0;
        for(var entry:mappings.getHandlerMethods().entrySet()) {
            if(!entry.getValue().getBeanType().getPackageName().startsWith("com.neighbortrade"))continue;
            for(String path:entry.getKey().getPatternValues())for(var method:entry.getKey().getMethodsCondition().getMethods()) {
                if(!path.startsWith("/api/"))continue;
                assertThat(document.path("paths").path(path).has(method.name().toLowerCase(Locale.ROOT))).as(method+" "+path).isTrue();count++;
            }
        }
        assertThat(count).isGreaterThan(40);
        String exportPath=System.getenv("OPENAPI_EXPORT_PATH");
        if(exportPath!=null && !exportPath.isBlank()) {
            java.nio.file.Files.write(java.nio.file.Path.of(exportPath),mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(document));
        }
    }
    @Test void schemaHidesAuthenticationPrincipalAndPreservesInt64IdsAndSecurity() throws Exception {
        var doc=contract();var schemas=doc.path("components").path("schemas");
        assertThat(schemas.has("AuthenticatedUser")).isFalse();
        assertThat(schemas.path("UserSummary").path("properties").path("id").path("format").asText()).isEqualTo("int64");
        assertThat(doc.path("paths").path("/api/auth/login").path("post").path("security").size()).isZero();
        assertThat(doc.path("paths").path("/api/my/products").path("get").path("security").get(0).has("bearerAuth")).isTrue();
    }
    @Test void optInDocumentationDoesNotMakeBusinessOrAdministrativeDataPublic() throws Exception {
        mvc.perform(get("/api/my/products")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/cancellation-reviews")).andExpect(status().isUnauthorized());
    }
    @Test void binaryImagesAreDocumentedAsImagesRatherThanJsonDtos() throws Exception {
        var doc=contract();
        assertThat(doc.path("paths").path("/api/products/{productId}/images/{imageId}").path("get")
                .path("responses").path("200").path("content").path("image/jpeg").path("schema").path("format").asText()).isEqualTo("binary");
        assertThat(doc.path("components").path("schemas").path("NotificationResponse").path("properties").path("businessId").path("nullable").asBoolean()).isTrue();
    }
    @Test void creationAndIdempotentUploadStatusesMatchTheImplementedProtocol() throws Exception {
        var paths=contract().path("paths");
        assertThat(paths.path("/api/auth/register").path("post").path("responses").has("201")).isTrue();
        assertThat(paths.path("/api/products").path("post").path("responses").has("201")).isTrue();
        var upload=paths.path("/api/my/products/{productId}/images").path("post").path("responses");
        assertThat(upload.has("200")).isTrue();assertThat(upload.has("201")).isTrue();
    }

    @Test void listingSchemasDoNotShadowMeetOrProductSuggestions() throws Exception {
        var doc = contract();
        var schemas = doc.at("/components/schemas");
        assertThat(schemas.at("/Input/properties/challenge").isMissingNode()).isFalse();
        assertThat(schemas.at("/Suggestion/properties/productId").isMissingNode()).isFalse();
        assertThat(schemas.at("/ListingInput/properties/photoConsent/type").asText()).isEqualTo("boolean");
        assertThat(schemas.at("/ListingSuggestion/properties/observation/type").asText()).isEqualTo("string");
        var request = doc.path("paths").path("/api/assistant/listing/draft").path("post").path("requestBody");
        assertThat(request.path("content").path("application/json").path("schema").path("$ref").asText())
                .isEqualTo("#/components/schemas/ListingInput");
    }
}
