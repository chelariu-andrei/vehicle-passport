package dev.qualitygate.analysis.application.port.out;

import java.util.List;
import java.util.Set;

/**
 * One run of a binary tool (for example google-java-format) in a module directory.
 *
 * <p>{@code fileArgs} is written, one per line, to {@code <report>.args} next to the report and handed to the tool as
 * a final {@code @<report>.args} argument (google-java-format reads its file list from there), so the command line
 * stays short on every platform. The tool's standard output is written to {@code report}.
 *
 * @param argv          the executable and its fixed arguments
 * @param fileArgs      arguments passed through the args file (may be empty)
 * @param report        module-relative output file below {@code target/}, e.g. {@code target/qg/formatting.txt}
 * @param okExitCodes   exit codes that are not a failure of the tool (for example 1 for "files would change")
 * @param stderrIsError true when any output on standard error means the tool could not do its job
 */
public record BinaryStep(List<String> argv, List<String> fileArgs, String report, Set<Integer> okExitCodes,
                         boolean stderrIsError) {

    public BinaryStep {
        argv = List.copyOf(argv);
        fileArgs = List.copyOf(fileArgs);
        okExitCodes = Set.copyOf(okExitCodes);
    }
}
