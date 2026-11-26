package io.github.oct8hacker.ledger.health;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.CannotCreateTransactionException;

/** Web-layer tests for {@code /v1/health}; the database check is mocked, so no database is needed. */
@WebMvcTest(HealthController.class)
class HealthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DatabaseHealthCheck databaseHealthCheck;

    @Test
    void returnsOkWhenTheDatabaseAnswers() throws Exception {
        mockMvc.perform(get("/v1/health"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value("ok"))
                .andExpect(jsonPath("$.database").value("ok"));
    }

    @Test
    void returns503ProblemDetailsWhenNoConnection() throws Exception {
        doThrow(new CannotGetJdbcConnectionException("jdbc:postgresql://secret-host:5432/ledger refused"))
                .when(databaseHealthCheck).check();

        mockMvc.perform(get("/v1/health"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("/problems/database-unavailable"))
                .andExpect(jsonPath("$.title").value("Database unavailable"))
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.detail").exists())
                // IF-11: no connection details, SQL or stack traces in the response.
                .andExpect(content().string(not(containsString("jdbc:"))))
                .andExpect(content().string(not(containsString("secret-host"))))
                .andExpect(content().string(not(containsString("Exception"))));
    }

    @Test
    void returns503ProblemDetailsWhenTheTransactionCannotStart() throws Exception {
        doThrow(new CannotCreateTransactionException("Could not open JDBC Connection"))
                .when(databaseHealthCheck).check();

        mockMvc.perform(get("/v1/health"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("/problems/database-unavailable"));
    }

    @Test
    void otherMethodsGet405ProblemDetails() throws Exception {
        mockMvc.perform(post("/v1/health"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }
}
