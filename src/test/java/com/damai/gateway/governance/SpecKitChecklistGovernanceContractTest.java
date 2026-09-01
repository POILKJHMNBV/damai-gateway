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
        }
    }

    @Test
    void requirementsChecklistIsCompleteAndHasNoPerSliceTemplate() throws IOException {
        String requirements = Files.readString(REQUIREMENTS);

        assertFalse(
                requirements.contains("Per-slice acceptance record"),
                "requirements.md must not contain an execution-time acceptance template");
        assertEquals(
                43,
                CHECKED_ITEM.matcher(requirements).results().count(),
                "requirements.md must retain exactly 43 checked quality gates");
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
}
