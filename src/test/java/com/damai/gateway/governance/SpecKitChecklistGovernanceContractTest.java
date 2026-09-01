package com.damai.gateway.governance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class SpecKitChecklistGovernanceContractTest {

    private static final Path CONSTITUTION =
            Path.of(".specify", "memory", "constitution.md");
    private static final Path AGENTS = Path.of("AGENTS.md");
    private static final Path FEATURE_ROOT =
            Path.of("specs", "001-production-grade-gateway");
    private static final Path CHECKLISTS = FEATURE_ROOT.resolve("checklists");
    private static final Path REQUIREMENTS = CHECKLISTS.resolve("requirements.md");
    private static final Path HANDOFF = FEATURE_ROOT.resolve("implementation-handoff.md");
    private static final Pattern ACC_TEMPLATE = Pattern.compile("\\bACC\\d{3}\\b");
    private static final Pattern CHECKED_ITEM =
            Pattern.compile("(?m)^- \\[x] CHK\\d{3}\\b");
    private static final Pattern UNCHECKED_ITEM = Pattern.compile("(?m)^- \\[ ] ");
    private static final Pattern COPY_REQUIREMENTS_DYNAMIC_CHECKBOX = Pattern.compile(
            "(?is)(复制|copy).{0,120}requirements\\.md.{0,120}(checkbox|复选框|\\[ \\])"
                    + "|requirements\\.md.{0,120}(checkbox|复选框|\\[ \\]).{0,120}(复制|copy)");
    private static final Set<String> ACCEPTANCE_STATUSES =
            Set.of("PENDING", "PASS", "N/A", "BLOCKED");

    @Test
    void checklistsContainOnlyPreImplementationRequirementQualityGates() throws IOException {
        List<Path> checklistFiles;
        try (Stream<Path> paths = Files.walk(CHECKLISTS)) {
            checklistFiles = paths.filter(Files::isRegularFile).toList();
        }

        assertFalse(checklistFiles.isEmpty(), "checklists/ must retain requirement-quality gates");
        for (Path checklist : checklistFiles) {
            String content = Files.readString(checklist);
            assertFalse(
                    ACC_TEMPLATE.matcher(content).find(),
                    () -> checklist + " must not contain an ACC### execution template");
            assertFalse(
                    UNCHECKED_ITEM.matcher(content).find(),
                    () -> checklist + " must not contain execution-time unchecked items");
            assertFalse(
                    content.contains("| Acceptance evidence | Status | Evidence / reason |"),
                    () -> checklist + " must not contain the dynamic acceptance status table");
        }
    }

    @Test
    void requirementsChecklistIsCompleteAndHasNoPerSliceTemplate() throws IOException {
        String requirements = Files.readString(REQUIREMENTS);

        assertFalse(
                requirements.contains("Per-slice acceptance record"),
                "requirements.md must not contain an execution-time acceptance template");
        assertEquals(
                54,
                CHECKED_ITEM.matcher(requirements).results().count(),
                "requirements.md must retain exactly 54 checked quality gates");
        assertFalse(
                UNCHECKED_ITEM.matcher(requirements).find(),
                "requirements.md must not contain unchecked items");
    }

    @Test
    void handoffOwnsTheDynamicAcceptanceEvidenceStatusTable() throws IOException {
        String handoff = Files.readString(HANDOFF);

        assertTrue(
                handoff.contains("### Dynamic acceptance evidence status table"),
                "implementation-handoff.md must own the dynamic acceptance template");
        assertTrue(
                handoff.contains("| Acceptance evidence | Status | Evidence / reason |"),
                "the dynamic acceptance template must be a status table");
        for (String status : List.of("PENDING", "PASS", "N/A", "BLOCKED")) {
            assertTrue(
                    handoff.contains("`" + status + "`"),
                    () -> "the handoff table rules must allow status " + status);
        }
        String table = handoff.substring(
                handoff.indexOf("| Acceptance evidence | Status | Evidence / reason |"),
                handoff.indexOf("随后执行 $speckit-implement"));
        List<String> statusCells = table.lines()
                .filter(line -> line.startsWith("|") && !line.contains("Acceptance evidence"))
                .filter(line -> !line.matches("\\|[-|]+\\|"))
                .map(line -> line.split("\\|", -1)[2].trim())
                .toList();
        assertEquals(10, statusCells.size(), "the handoff must retain all acceptance evidence rows");
        assertTrue(
                statusCells.stream().allMatch(ACCEPTANCE_STATUSES::contains),
                "every acceptance evidence row must use an approved status");
        assertFalse(
                ACC_TEMPLATE.matcher(handoff).find(),
                "the handoff must use status rows instead of ACC### checkboxes");
        assertFalse(
                COPY_REQUIREMENTS_DYNAMIC_CHECKBOX.matcher(handoff).find(),
                "the handoff must not require copying dynamic checkboxes from requirements.md");
    }

    @Test
    void governanceDocumentsAgreeOnContractComposabilityAndFailureOwnership()
            throws IOException {
        List<String> documents = readGovernanceDocuments();

        assertRulePresentInAll(
                documents,
                "contract composability field matrix",
                "provider validation/normalization",
                "consumer acceptance",
                "transformation",
                "information loss",
                "failure owner",
                "boundary vectors",
                "test");
        assertRulePresentInAll(
                documents,
                "failure ownership taxonomy",
                "INPUT_VALIDATION_FAILURE",
                "FACT/INTERNAL_MAPPING_FAILURE",
                "APPLICATION_PORT_FAILURE",
                "OUTBOUND_ADMISSION_FAILURE",
                "EXTERNAL_DELIVERY_FAILURE");
        assertRulePresentInAll(
                documents,
                "governance-to-runtime failure mapping",
                "governance evidence classification",
                "runtime");
    }

    @Test
    void governanceDocumentsAgreeOnRiskTriggeredExecutionModes() throws IOException {
        List<String> documents = readGovernanceDocuments();

        assertRulePresentInAll(
                documents,
                "ordinary two-stage execution mode",
                "candidate implementation",
                "fresh-session independent acceptance");
        assertRulePresentInAll(
                documents,
                "high-risk four-stage execution mode",
                "contract closure",
                "fresh-session independent contract acceptance",
                "candidate implementation",
                "fresh-session independent implementation acceptance");
        assertRulePresentInAll(
                documents,
                "high-risk contract triggers",
                "application port",
                "provider",
                "consumer",
                "regex",
                "checksum",
                "TTL",
                "fencing",
                "linearization",
                "security",
                "audit",
                "identity");
    }

    @Test
    void governanceDocumentsAgreeOnSpecKitArtifactConsumption() throws IOException {
        List<String> documents = readGovernanceDocuments();

        assertRulePresentInAll(documents, "skill consumption", "SKILL.md");
        assertRulePresentInAll(
                documents,
                "checklist ownership",
                "checklists/",
                "pre-implementation",
                "implementation-handoff.md");
    }

    private static List<String> readGovernanceDocuments() throws IOException {
        return List.of(
                Files.readString(CONSTITUTION),
                Files.readString(AGENTS),
                Files.readString(REQUIREMENTS),
                Files.readString(HANDOFF));
    }

    private static void assertRulePresentInAll(
            List<String> documents, String rule, String... requiredFragments) {
        for (String document : documents) {
            String normalizedDocument = document.replaceAll("\\s+", " ");
            for (String fragment : requiredFragments) {
                assertTrue(
                        normalizedDocument.contains(fragment.replaceAll("\\s+", " ")),
                        () -> rule + " must contain fragment: " + fragment);
            }
        }
    }
}
