package azzam.core.rank;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Tests the optional CommandWhitelist audit without requiring that plugin on the build server. */
public final class CommandWhitelistAuditSelfTest {
    private CommandWhitelistAuditSelfTest() {}

    public static void main(String[] args) throws IOException {
        String fixture;
        try (InputStream input = CommandWhitelistAuditSelfTest.class.getResourceAsStream("/fixtures/plugins/CommandWhitelist/config.yml")) {
            if (input == null) throw new IllegalStateException("The committed optional CommandWhitelist fixture is missing.");
            fixture = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }

        // validate the example integration config separately from core rank tests; MOD uses /azzamcore, never standalone /troll.
        List<String> expectedClean = CommandWhitelistAudit.inspect(fixture);
        if (!expectedClean.isEmpty()) {
            throw new IllegalStateException("The committed optional CommandWhitelist fixture has audit findings: " + expectedClean);
        }
        // a top-level groups key at byte zero is valid YAML and must not be mistaken for a missing section.
        String groupsFirst = fixture.substring(fixture.indexOf("groups:"));
        if (!CommandWhitelistAudit.inspect(groupsFirst).isEmpty()) {
            throw new IllegalStateException("The optional audit must accept a config whose groups section is the first line.");
        }

        String missingRoot = fixture.replaceFirst("(?m)^    - azzamcore\\R", "");
        List<String> missingRootFindings = CommandWhitelistAudit.inspect(missingRoot);
        if (missingRootFindings.size() != 1 || missingRootFindings.stream().noneMatch(issue -> issue.contains("Group 'mod' is missing commands") && issue.contains("azzamcore"))) {
            throw new IllegalStateException("The optional audit must identify a missing MOD /azzamcore root entry.");
        }

        // /troll is owned by TrollBoss+ on this server and must remain outside AzzamCore's optional integration audit.
        String externalTrollCommand = fixture.replaceFirst("(?m)^    - azzamcore$", "    - azzamcore\n    - troll");
        if (!CommandWhitelistAudit.inspect(externalTrollCommand).isEmpty()) {
            throw new IllegalStateException("The optional audit must ignore /troll because another installed plugin owns it.");
        }

        // adding /troll to an unrelated rank must not produce a false AzzamCore command warning.
        String adminTrollCommand = fixture.replaceFirst("(?m)(  admin:\\R    commands:\\R)", "$1    - troll\n");
        if (!CommandWhitelistAudit.inspect(adminTrollCommand).isEmpty()) {
            throw new IllegalStateException("External /troll registrations must not affect the AzzamCore command audit.");
        }

        // unexpected allow-listing of the AzzamCore root command remains an actionable optional-integration finding.
        String adminRootCommand = fixture.replaceFirst("(?m)(  admin:\\R    commands:\\R)", "$1    - azzamcore\n");
        if (CommandWhitelistAudit.inspect(adminRootCommand).stream().noneMatch(issue -> issue.contains("unexpected group(s): [admin]"))) {
            throw new IllegalStateException("The optional audit must flag /azzamcore in an unauthorized group.");
        }

        System.out.println("Optional command-filter checks passed.");
    }
}
