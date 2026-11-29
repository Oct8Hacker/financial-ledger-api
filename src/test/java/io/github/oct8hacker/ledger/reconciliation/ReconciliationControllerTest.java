package io.github.oct8hacker.ledger.reconciliation;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.oct8hacker.ledger.chain.CheckpointStore;
import io.github.oct8hacker.ledger.security.AdminKey;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.CannotCreateTransactionException;

@WebMvcTest(ReconciliationController.class)
@Import(AdminKey.class)
@Tag("FR-5")
class ReconciliationControllerTest {
    private static final String PATH = "/v1/reconciliation";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private Environment environment;

    @MockitoBean
    private CheckpointStore checkpoints;

    @MockitoBean
    private ReconciliationService service;

    @Test
    @Tag("FR-5.1")
    void rejectsMissingWrongAndRepeatedKeysBeforeReading() throws Exception {
        mvc.perform(get(PATH).param("admin_key", "ignored"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("/problems/admin-key-required"));
        mvc.perform(get(PATH).header(AdminKey.HEADER, "incorrect"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(PATH).header(AdminKey.HEADER, key(), key()))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(checkpoints, service);
    }

    @Test
    @Tag("FR-5.9")
    void reportsMissingCheckpointStorageAsIncomplete() throws Exception {
        when(checkpoints.capture()).thenThrow(new IOException("private path"));
        mvc.perform(get(PATH).header(AdminKey.HEADER, key()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("/problems/checkpoint-unavailable"))
                .andExpect(jsonPath("$.snapshot_time").doesNotExist());
        verifyNoInteractions(service);
    }

    @Test
    @Tag("FR-5.9")
    void reportsDatabaseFailureAsIncomplete() throws Exception {
        var genesis = new CheckpointStore.Anchor(0, null, "0".repeat(64), Instant.EPOCH);
        when(checkpoints.capture()).thenReturn(List.of(genesis));
        when(service.scan(List.of(genesis))).thenThrow(new CannotCreateTransactionException("private database"));
        mvc.perform(get(PATH).header(AdminKey.HEADER, key()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("/problems/database-unavailable"))
                .andExpect(jsonPath("$.snapshot_time").doesNotExist());
    }

    private String key() {
        return environment.getRequiredProperty("LEDGER_ADMIN_KEY");
    }
}
