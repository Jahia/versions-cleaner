package org.jahia.community.versionscleaner.graphql;

import org.junit.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests for the naming and sizing rules of the test-helper mutations of {@link VersionsCleanerMutation}.
 */
public class VersionsCleanerMutationTest {

    private final VersionsCleanerMutation mutation = new VersionsCleanerMutation();

    @Test
    public void testNodeNameIsPrefixedSuffix() {
        assertThat(VersionsCleanerMutation.testNodeName("correctness-keep")).isEqualTo("vc-test-correctness-keep");
        assertThat(VersionsCleanerMutation.testNodeName("Integrity_2")).isEqualTo("vc-test-Integrity_2");
    }

    @Test
    public void testNodeNameIsASingleSegmentOfPlainCharacters() {
        for (String name : new String[]{null, "", ".", "..", "reports/2024", "a/../b", "my node", "a:b"}) {
            assertThatThrownBy(() -> VersionsCleanerMutation.testNodeName(name))
                    .as("name %s", name)
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    public void testNodeNameLengthIsBounded() {
        final String longest = "n".repeat(64);
        assertThat(VersionsCleanerMutation.testNodeName(longest)).endsWith(longest);
        assertThatThrownBy(() -> VersionsCleanerMutation.testNodeName(longest + "n"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void versionCountDefaultsToOneAndIsBounded() {
        assertThat(VersionsCleanerMutation.testVersionCount(null)).isEqualTo(1);
        assertThat(VersionsCleanerMutation.testVersionCount(5)).isEqualTo(5);
        assertThat(VersionsCleanerMutation.testVersionCount(VersionsCleanerMutation.MAX_TEST_VERSIONS))
                .isEqualTo(VersionsCleanerMutation.MAX_TEST_VERSIONS);
        assertThatThrownBy(() -> VersionsCleanerMutation.testVersionCount(-1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> VersionsCleanerMutation.testVersionCount(VersionsCleanerMutation.MAX_TEST_VERSIONS + 1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void everyHelperChecksTheNameBeforeOpeningASession() {
        assertThatThrownBy(() -> mutation.createTestVersions("reports/2024", 2))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> mutation.createReferencedOrphanHistory("reports/2024"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> mutation.deleteTestNode("reports/2024"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void createTestVersionsChecksTheCountBeforeOpeningASession() {
        assertThatThrownBy(() -> mutation.createTestVersions("bounded", VersionsCleanerMutation.MAX_TEST_VERSIONS + 1))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
