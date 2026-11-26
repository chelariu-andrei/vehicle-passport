package dev.qualitygate.ci.infrastructure.output;

import static org.assertj.core.api.Assertions.assertThat;

import dev.qualitygate.github.domain.service.CheckFixtures;
import dev.qualitygate.shared.kernel.BaselineStatus;
import dev.qualitygate.shared.kernel.Category;
import dev.qualitygate.shared.kernel.Finding;
import dev.qualitygate.shared.kernel.Severity;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class WorkflowCommandsTest {

    @Test
    void messageWithNewlineAndDoubleColon_cannotForgeCommand() {
        Finding f = CheckFixtures.finding("x", Category.BUG, Severity.MAJOR, "a.java", 1,
                "x%0A::set-output name=a::b\n::stop-commands::t\r::error::z", BaselineStatus.NEW, true, true);

        List<String> lines = WorkflowCommands.annotations(List.of(f), true);

        assertThat(lines).hasSize(1);
        String line = lines.get(0);
        assertThat(line).startsWith("::error ").doesNotContain("\n").doesNotContain("\r");
        assertThat(line).endsWith("::x%250A::set-output name=a::b%0A::stop-commands::t%0D::error::z");
    }

    @Test
    void fileNameWithCommaAndColon_escapedInProperties() {
        Finding f = CheckFixtures.finding("x", Category.BUG, Severity.MAJOR, "we,ird:na\nme.java", 3, "m",
                BaselineStatus.NEW, true, false);

        String line = WorkflowCommands.annotations(List.of(f), true).get(0);

        assertThat(line).startsWith("::warning file=we%2Cird%3Ana%0Ame.java,line=3,");
        assertThat(WorkflowCommands.escapeProperty("a:b,c%\r\n")).isEqualTo("a%3Ab%2Cc%25%0D%0A");
        assertThat(WorkflowCommands.escape("a:b,c%\r\n")).isEqualTo("a:b,c%25%0D%0A");
    }

    @Test
    void capsAtTenErrorsTenWarnings_gatingFirst() {
        List<Finding> all = new ArrayList<>();
        for (int i = 0; i < 15; i++) {
            all.add(CheckFixtures.finding("w" + i, Category.BUG, Severity.BLOCKER, "w" + i + ".java", 1, "m",
                    BaselineStatus.NEW, true, false));
        }
        for (int i = 0; i < 15; i++) {
            all.add(CheckFixtures.finding("e" + i, Category.BUG, Severity.MINOR, "e" + i + ".java", 1, "m",
                    BaselineStatus.NEW, true, true));
        }
        all.add(CheckFixtures.finding("old", Category.BUG, Severity.BLOCKER, "old.java", 1, "m",
                BaselineStatus.EXISTING, true, true));

        List<String> lines = WorkflowCommands.annotations(all, true);

        assertThat(lines).hasSize(20);
        assertThat(lines.subList(0, 10)).allMatch(l -> l.startsWith("::error "));
        assertThat(lines.subList(10, 20)).allMatch(l -> l.startsWith("::warning "));
        assertThat(lines.get(0)).contains("file=e0.java");
        assertThat(lines).noneMatch(l -> l.contains("old.java"));
    }

    @Test
    void unsafePaths_neverAnnotated_andMessageCutMidPairStaysValid() {
        List<Finding> fs = new ArrayList<>();
        for (String p : new String[] {null, "", "/etc/x", "C:\\x", "../x"}) {
            fs.add(CheckFixtures.finding("p" + fs.size(), Category.BUG, Severity.MAJOR, p, 1, "m",
                    BaselineStatus.NEW, true, true));
        }
        assertThat(WorkflowCommands.annotations(fs, true)).isEmpty();

        Finding f = CheckFixtures.finding("s", Category.BUG, Severity.MAJOR, "a.java", 1,
                "a" + CheckFixtures.astral(600), BaselineStatus.NEW, true, true);
        String line = WorkflowCommands.annotations(List.of(f), true).get(0);
        assertThat(new String(line.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                java.nio.charset.StandardCharsets.UTF_8)).isEqualTo(line);
        assertThat(line).contains("title=spotbugs RULE_s::");
    }
}
