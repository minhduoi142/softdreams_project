package com.Minh.backend.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class SwaggerOpenApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void openApiDocs_exposesAllEnginePathsAndMetadata() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openapi", notNullValue()))
                .andExpect(jsonPath("$.info.title", is("Idempotent Payment & Invoice Webhook Engine API")))
                .andExpect(jsonPath("$.paths['/api/v1/health']", notNullValue()))
                .andExpect(jsonPath("$.paths['/api/v1/invoices']", notNullValue()))
                .andExpect(jsonPath("$.paths['/api/v1/invoices/{id}/transactions']", notNullValue()))
                .andExpect(jsonPath("$.paths['/api/v1/invoices/{id}/cancel']", notNullValue()))
                .andExpect(jsonPath("$.paths['/api/v1/webhooks/{provider}']", notNullValue()))
                .andExpect(jsonPath("$.paths['/api/v1/simulator/sign-and-send']", notNullValue()))
                .andExpect(jsonPath("$.paths['/api/v1/admin/webhooks']", notNullValue()))
                .andExpect(jsonPath("$.paths['/api/v1/admin/webhooks/{id}/replay']", notNullValue()))
                .andExpect(jsonPath("$.paths['/api/v1/admin/summary']", notNullValue()));
    }

    @Test
    void swaggerUiHtml_redirectsAndServesInteractiveUi() throws Exception {
        mockMvc.perform(get("/swagger-ui.html"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", containsString("/swagger-ui/index.html")));

        mockMvc.perform(get("/swagger-ui/index.html"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Swagger UI")));
    }
}
