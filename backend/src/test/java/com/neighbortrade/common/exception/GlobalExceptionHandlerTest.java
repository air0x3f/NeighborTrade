package com.neighbortrade.common.exception;

import com.neighbortrade.common.api.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("test")
@Import(GlobalExceptionHandlerTest.TestErrorController.class)
class GlobalExceptionHandlerTest {

    @Test void jsonOnlyClientCannotSelectPdf() throws Exception {
        mockMvc.perform(get("/api/trading/1/receipt.pdf").accept(MediaType.APPLICATION_JSON))
            .andExpect(status().isNotAcceptable()).andExpect(content().string(""));
    }

    @Test
    void unknownRouteReturnsNotFoundWithoutEchoingPath() throws Exception {
        mockMvc.perform(get("/api/no-route-v20-example"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Resource not found"));
    }

    @Autowired
    private MockMvc mockMvc;

    @Test
    void expectedApiExceptionUsesItsStatusAndCode() throws Exception {
        mockMvc.perform(get("/test/api-error"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("missing test resource"));
    }

    @Test
    void unexpectedExceptionDoesNotLeakItsMessage() throws Exception {
        mockMvc.perform(get("/test/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.message").value("Internal server error"));
    }

    @RestController
    static class TestErrorController {

        @GetMapping("/test/api-error")
        public void apiError() {
            throw new ApiException(ErrorCode.NOT_FOUND, "missing test resource");
        }

        @GetMapping("/test/boom")
        public void boom() {
            throw new IllegalStateException("secret-like internal detail");
        }
    }
}