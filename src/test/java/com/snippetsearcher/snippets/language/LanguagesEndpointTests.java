package com.snippetsearcher.snippets.language;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.snippetsearcher.snippets.security.TestUsers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class LanguagesEndpointTests {

    @Autowired private MockMvc mvc;

    // La extensión es ps: los tests de Cypress de la cátedra suben archivos .ps.
    @Test
    void listsPrintScriptWithItsExtension() throws Exception {
        mvc.perform(get("/languages").with(TestUsers.ana()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].language").value("printscript"))
                .andExpect(jsonPath("$[0].extension").value("ps"))
                .andExpect(jsonPath("$[0].versions[0]").value("1.0"))
                .andExpect(jsonPath("$[0].versions[1]").value("1.1"))
                .andExpect(jsonPath("$[0].defaultVersion").value("1.1"));
    }
}
