package com.neighbortrade.module.product;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class CategoryPublicTreeIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SnowflakeIdGenerator idGenerator;

    private ProductTestFixture fixture;

    @BeforeEach
    void setUp() {
        fixture = new ProductTestFixture(jdbcTemplate, idGenerator);
    }

    @Test
    void treeContainsActiveParentsAndChildrenButNotInactiveBranch() throws Exception {
        long parent = fixture.createCategory(null, unique("TREE_PARENT"), 10, true);
        long child = fixture.createCategory(parent, unique("TREE_CHILD"), 10, true);
        long inactiveParent = fixture.createCategory(null, unique("TREE_INACTIVE"), 20, false);
        long hiddenChild = fixture.createCategory(inactiveParent, unique("TREE_HIDDEN"), 10, true);

        JsonNode tree = getTree();
        Set<Long> ids = collectIds(tree.path("data"));

        assertThat(ids).contains(parent, child);
        assertThat(ids).doesNotContain(inactiveParent, hiddenChild);
    }

    @Test
    void cycleDoesNotCauseInfiniteRecursionAndIsExcluded() throws Exception {
        long first = fixture.createCategory(null, unique("CYCLE_A"), 30, true);
        long second = fixture.createCategory(first, unique("CYCLE_B"), 10, true);
        jdbcTemplate.update("UPDATE categories SET parent_id = ? WHERE id = ?", second, first);

        JsonNode tree = getTree();
        Set<Long> ids = collectIds(tree.path("data"));

        assertThat(ids).doesNotContain(first, second);
    }

    private JsonNode getTree() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/categories/tree"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private static Set<Long> collectIds(JsonNode nodes) {
        Set<Long> ids = new HashSet<>();
        collect(nodes, ids);
        return ids;
    }

    private static void collect(JsonNode nodes, Set<Long> ids) {
        for (JsonNode node : nodes) {
            long id = node.path("id").asLong();
            // A repeated id would indicate a malformed tree; the recursive
            // collector itself is also bounded by valid in-memory JSON.
            assertThat(ids.add(id)).as("duplicate category id %s", id).isTrue();
            collect(node.path("children"), ids);
        }
    }

    private static String unique(String prefix) {
        return prefix + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }
}