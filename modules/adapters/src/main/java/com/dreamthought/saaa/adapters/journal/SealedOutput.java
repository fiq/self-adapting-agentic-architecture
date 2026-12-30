package com.dreamthought.saaa.adapters.journal;

import com.dreamthought.saaa.domain.CheckStatus;
import com.dreamthought.saaa.domain.SealedReport;
import java.util.stream.Collectors;

public final class SealedOutput {
    private SealedOutput() {}

    public static String counts(SealedReport report) {
        return "concordant %d, discordant %d, tied %d; left out %d".formatted(
                report.concordant(), report.discordant(), report.tied(), report.leftOut());
    }

    public static String summary(SealedReport report) {
        String scores = report.results().stream()
                .map(row -> row.candidateId() + " " + row.passed() + "/" + row.total())
                .collect(Collectors.joining(", "));
        return "Sealed check " + report.setId().value() + "  " + scores + "  " + counts(report);
    }

    public static String render(SealedReport report) {
        var text = new StringBuilder("### Sealed check\n\nSet " + report.setId().value() + "\n\n")
                .append("| rank | candidate | passed/total | failed checks |\n|---:|---|---:|---|\n");
        for (var row : report.results()) {
            String failed = row.checks().stream().filter(check -> check.status() != CheckStatus.PASSED)
                    .map(check -> cell(check.name() + " (" + reason(check.summary()) + ")")).collect(Collectors.joining(", "));
            text.append("| %d | %s | %d/%d | %s |%n".formatted(
                    row.rank(), cell(row.candidateId()), row.passed(), row.total(), failed));
        }
        return text.append("\n").append(counts(report))
                .append("\n\nThis comparison is evidence, not a verdict.\n").toString();
    }

    /** The first line of a failure summary, cut to 60 characters; the ledger keeps it whole. */
    private static String reason(String summary) {
        String first = summary.lines().findFirst().orElse("");
        return first.length() <= 60 ? first : first.substring(0, 57) + "...";
    }

    private static String cell(String value) {
        return value.replace("|", "&#124;").replaceAll("\\R", " ");
    }
}
