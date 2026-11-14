package com.elciocestari.msprodutos.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class ProductControllerTest {
    @Autowired
    private MockMvc mockMvc;

    @Test
    void returnsProductBySlug() throws Exception {
        mockMvc.perform(get("/products/premium"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slug").value("premium"))
                .andExpect(jsonPath("$.name").value("Plano Premium"))
                .andExpect(jsonPath("$.description").value("Assinatura mensal com catálogo completo"))
                .andExpect(jsonPath("$.price").value(39.90))
                .andExpect(jsonPath("$.currency").value("BRL"));
    }

    @Test
    void returnsEveryCatalogProduct() throws Exception {
        mockMvc.perform(get("/products/basico"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.price").value(19.90));
        mockMvc.perform(get("/products/familia"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.price").value(59.90));
    }

    @Test
    void returns404WhenProductDoesNotExist() throws Exception {
        mockMvc.perform(get("/products/ultra"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Product not found: ultra"));
    }

    @Test
    void returns404ForUnknownRoute() throws Exception {
        mockMvc.perform(get("/unknown"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void returns405ForUnsupportedMethod() throws Exception {
        mockMvc.perform(post("/products/premium"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
    }
}
