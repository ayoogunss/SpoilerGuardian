package com.spoilerguardian;

import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

public final class TestViewer {
    private TestViewer() {}

    public static String login(MockMvc mvc, ObjectMapper json) throws Exception {
        String name = "fan" + UUID.randomUUID().toString().substring(0, 8);
        String credentials = """
                "email":"%s@example.org","password":"local test only passphrase"
                """.formatted(name);
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + name + "\"," + credentials + "}")).andExpect(status().isCreated());
        String response = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{" + credentials + "}")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(response).get("accessToken").asString();
    }
}
