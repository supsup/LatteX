package com.lattex.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lattex.parse.MathParser;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Exercises the CLI plumbing in {@link Main} via its stream-injectable {@link Main#run}. */
final class MainTest {

    private record Result(int code, String out, String err) {
    }

    private static Result invoke(String... args) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int code = Main.run(args,
            new PrintStream(out, true, StandardCharsets.UTF_8),
            new PrintStream(err, true, StandardCharsets.UTF_8));
        return new Result(code, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    @Test
    void rendersExpressionFromArgvToSvg() {
        Result r = invoke("\\frac{a}{b}");
        assertEquals(0, r.code(), () -> "stderr: " + r.err());
        assertEquals(com.lattex.api.LatteX.render("\\frac{a}{b}") + System.lineSeparator(), r.out(),
            "the new stdout check must not change successful one-shot bytes");
        assertTrue(r.out().startsWith("<svg"), "should emit an SVG document");
        assertTrue(r.out().contains("</svg>"), "SVG should be closed");
        assertTrue(r.out().contains("<path"), "a fraction should contain glyph paths");
    }

    @Test
    void joinsMultiplePositionalTokens() {
        Result r = invoke("x^2", "+", "y^2");
        assertEquals(0, r.code(), () -> "stderr: " + r.err());
        assertTrue(r.out().startsWith("<svg"));
    }

    @Test
    void inlineFlagRendersTextStyleDifferentFromDisplay() {
        Result display = invoke("\\frac{a}{b}");
        Result inline = invoke("--inline", "\\frac{a}{b}");
        assertEquals(0, inline.code(), () -> "stderr: " + inline.err());
        assertTrue(inline.out().startsWith("<svg"), "inline still emits an SVG");
        assertTrue(inline.out().contains("<path"), "inline fraction still has glyph paths");
        assertNotEquals(display.out(), inline.out(),
            "--inline (text style) should differ from the default display render");
    }

    @Test
    void helpExitsZeroAndPrintsUsage() {
        Result r = invoke("--help");
        assertEquals(0, r.code());
        assertTrue(r.out().contains("USAGE"), "help should show usage");
        // Match the whole command. An extra switch or a decoded backslash can change the input.
        List<String> examples = r.out().lines().map(String::stripLeading)
            .filter(line -> line.startsWith("printf ")).toList();
        assertEquals(List.of(
            "printf '%s\\n' 'EXPRESSION' | lattex [OPTIONS]",
            "printf '%s\\n' '\\sqrt{2}' | lattex",
            "printf '%s\\n' 'x^2' '\\frac{a}{b}' | lattex --batch",
            "printf '%s\\0' 'x^2' '\\frac{a}{b}' | lattex --batch -0"
        ), examples);
        assertTrue(r.out().contains("Requires --batch."));
    }

    @Test
    void versionExitsZero() {
        Result r = invoke("--version");
        assertEquals(0, r.code());
        // Single-sourced: --version must equal the build version (from
        // lattex-version.properties, stamped by Gradle from project.version). No
        // hardcoded version string here or in Main — so the CLI cannot drift.
        String expected = "lattex " + buildVersion();
        assertTrue(r.out().trim().equals(expected),
            "CLI --version must match the build artifact version: expected '"
                + expected + "' but got " + r.out());
    }

    private static String buildVersion() {
        try (java.io.InputStream in =
                 MainTest.class.getResourceAsStream("/lattex-version.properties")) {
            java.util.Properties props = new java.util.Properties();
            props.load(in);
            String v = props.getProperty("version");
            assertTrue(v != null && !v.isBlank() && !v.contains("${"),
                "lattex-version.properties must be Gradle-expanded to a real version, got: " + v);
            return v.strip();
        } catch (java.io.IOException e) {
            throw new AssertionError("lattex-version.properties must be on the test classpath", e);
        }
    }

    @Test
    void unknownOptionIsUsageError() {
        Result r = invoke("--bogus");
        assertEquals(2, r.code());
        assertTrue(r.err().contains("unknown option"));
    }

    @Test
    void missingOutputArgumentIsUsageError() {
        Result r = invoke("-o");
        assertEquals(2, r.code());
        assertTrue(r.err().contains("requires a FILE"));
    }

    @Test
    void invalidLatexIsRenderError() {
        Result r = invoke("\\frac{a}"); // missing denominator
        assertEquals(1, r.code());
        assertTrue(r.err().contains("invalid LaTeX") || r.err().contains("could not render"));
    }

    @Test
    void doubleDashTreatsFollowingAsExpression() {
        Result r = invoke("--", "x^2");
        assertEquals(0, r.code(), () -> "stderr: " + r.err());
        assertTrue(r.out().startsWith("<svg"));
    }

    @Test
    void rendersExpressionFromStdinWhenNoArgv() {
        // Exercises the streaming (LTX-09, plan ac28238e) NO_DELIMITER stdin path.
        Result r = invokeStdin("\\sqrt{2}");
        assertEquals(0, r.code(), () -> "stderr: " + r.err());
        assertTrue(r.out().startsWith("<svg"));
        assertTrue(r.out().contains("</svg>"));
    }

    @Test
    void stdinExpressionIsStrippedOfSurroundingWhitespace() {
        Result r = invokeStdin("  \n  x^2  \n\n");
        assertEquals(0, r.code(), () -> "stderr: " + r.err());
        assertTrue(r.out().startsWith("<svg"));
    }

    @Test
    void writesToOutputFile(@TempDir Path dir) throws Exception {
        Path svg = dir.resolve("out.svg");
        Result r = invoke("-o", svg.toString(), "x^2");
        assertEquals(0, r.code(), () -> "stderr: " + r.err());
        assertTrue(r.out().isEmpty(), "nothing should go to stdout when writing a file");
        String written = Files.readString(svg, StandardCharsets.UTF_8);
        assertTrue(written.startsWith("<svg") && written.contains("</svg>"), "file should hold the SVG");
    }

    @Test
    void closedStdoutMakesOneShotFailWithABoundedDiagnostic() {
        PrintStream closedOut =
            new PrintStream(OutputStream.nullOutputStream(), false, StandardCharsets.UTF_8);
        closedOut.close();
        ByteArrayOutputStream errBytes = new ByteArrayOutputStream();

        int code = Main.run(new String[] {"x^2"}, closedOut,
            new PrintStream(errBytes, true, StandardCharsets.UTF_8));

        String diagnostic = errBytes.toString(StandardCharsets.UTF_8);
        assertEquals(1, code, "silently lost SVG output must never exit successfully");
        assertEquals("lattex: error: failed to write output to stdout; output may be incomplete"
            + System.lineSeparator(), diagnostic);
        assertTrue(diagnostic.length() < 200, "stdout failure diagnostics must stay bounded");
    }

    @Test
    void closedProcessStdoutMakesTheRealJvmExitNonzero() throws Exception {
        String javaName = System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java";
        String java = Path.of(System.getProperty("java.home"), "bin", javaName).toString();
        Process process = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"),
            Main.class.getName()).start();
        try {
            // Closing the parent's read end gives the child a real closed pipe, not only
            // an injected PrintStream seam. The child blocks reading its expression from
            // stdin until after that close, making the ordering deterministic.
            process.getInputStream().close();
            try (OutputStream childStdin = process.getOutputStream()) {
                childStdin.write("x^2".getBytes(StandardCharsets.UTF_8));
            }
            assertTrue(process.waitFor(10, TimeUnit.SECONDS), "the child CLI should terminate");
            String diagnostic =
                new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(1, process.exitValue(),
                "Main.main must map the detected stdout failure to a nonzero process exit");
            assertEquals("lattex: error: failed to write output to stdout; output may be incomplete"
                + System.lineSeparator(), diagnostic);
            assertTrue(diagnostic.length() < 200, "process diagnostics must stay bounded");
        } finally {
            process.destroyForcibly();
        }
    }

    @Test
    void stdoutFlushFailureMakesOneShotFailWithoutEchoingTheException() {
        FlushFailingOutputStream failingOut = new FlushFailingOutputStream();
        ByteArrayOutputStream errBytes = new ByteArrayOutputStream();

        int code = Main.run(new String[] {"x^2"},
            new PrintStream(failingOut, false, StandardCharsets.UTF_8),
            new PrintStream(errBytes, true, StandardCharsets.UTF_8));

        String diagnostic = errBytes.toString(StandardCharsets.UTF_8);
        assertEquals(1, code, "a flush failure means the SVG was not delivered reliably");
        assertTrue(failingOut.bytes().startsWith("<svg"),
            "the injected failure must occur at flush, after the write path ran");
        assertEquals("lattex: error: failed to write output to stdout; output may be incomplete"
            + System.lineSeparator(), diagnostic);
        assertTrue(diagnostic.length() < 200,
            "the injected 10,000-character exception message must not reach stderr");
    }

    // --- batch mode (plan e25aa315) -----------------------------------------

    /** Invoke with a stdin payload via the stream-injectable 4-arg run. */
    private static Result invokeStdin(String stdin, String... args) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        InputStream in = new ByteArrayInputStream(stdin.getBytes(StandardCharsets.UTF_8));
        int code = Main.run(args, in,
            new PrintStream(out, true, StandardCharsets.UTF_8),
            new PrintStream(err, true, StandardCharsets.UTF_8));
        return new Result(code, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    /** Split a NUL-terminated batch stdout into its records (drops the trailing empty). */
    private static String[] records(String out) {
        String[] parts = out.split("\0", -1);
        // A trailing NUL yields a final empty element — drop it.
        if (parts.length > 0 && parts[parts.length - 1].isEmpty()) {
            return java.util.Arrays.copyOf(parts, parts.length - 1);
        }
        return parts;
    }

    @Test
    void batchRendersManyExpressionsInOrderOneProcess() {
        Result r = invokeStdin("x^2\n\\frac{a}{b}\n\\sqrt{2}\n", "--batch");
        assertEquals(0, r.code(), () -> "stderr: " + r.err());
        assertEquals(com.lattex.api.LatteX.render("x^2") + "\0"
            + com.lattex.api.LatteX.render("\\frac{a}{b}") + "\0"
            + com.lattex.api.LatteX.render("\\sqrt{2}") + "\0", r.out(),
            "per-record flush checks must not change successful batch bytes");
        String[] recs = records(r.out());
        assertEquals(3, recs.length, "three inputs -> three records");
        for (String rec : recs) {
            assertTrue(rec.startsWith("<svg") && rec.contains("</svg>"), "each record is a complete SVG");
        }
        // Order preserved: the fraction (record 2) is the one with a fraction rule <rect>.
        assertTrue(recs[1].contains("<rect"), "the fraction renders in position 2");
    }

    @Test
    void batchSkipsBlankLinesAndTrailingSeparator() {
        Result r = invokeStdin("x^2\n\n\ny^2\n", "--batch");
        assertEquals(0, r.code(), () -> "stderr: " + r.err());
        assertEquals(2, records(r.out()).length, "blank lines produce no records");
    }

    @Test
    void batchIsolatesAPerRecordErrorWithoutAbortingSiblings() {
        // Middle expression is malformed; the two valid siblings must still render.
        Result r = invokeStdin("x^2\n\\frac{a}\ny^2\n", "--batch");
        assertEquals(1, r.code(), "a failed record makes the batch exit 1");
        String[] recs = records(r.out());
        assertEquals(3, recs.length, "still one record per input");
        assertTrue(recs[0].startsWith("<svg"), "first sibling rendered");
        assertTrue(recs[1].startsWith("lattex: error:"), "the bad record is a marked error, in place");
        assertTrue(recs[2].startsWith("<svg"), "second sibling rendered despite the earlier failure");
    }

    @Test
    void batchStdoutFailureKeepsOnlyTheConfirmedPrefixAndFailsHonestly() {
        Result firstRecord = invokeStdin("x^2\n", "--batch");
        byte[] confirmedPrefix = firstRecord.out().getBytes(StandardCharsets.UTF_8);
        FailAfterBytesOutputStream failingOut =
            new FailAfterBytesOutputStream(confirmedPrefix.length);
        ByteArrayOutputStream errBytes = new ByteArrayOutputStream();
        InputStream in =
            new ByteArrayInputStream("x^2\ny^2\nz^2\n".getBytes(StandardCharsets.UTF_8));

        int code = Main.run(new String[] {"--batch"}, in,
            new PrintStream(failingOut, false, StandardCharsets.UTF_8),
            new PrintStream(errBytes, true, StandardCharsets.UTF_8));

        String diagnostic = errBytes.toString(StandardCharsets.UTF_8);
        assertEquals(1, code, "partial batch output must never exit successfully");
        assertEquals(firstRecord.out(), failingOut.bytes(),
            "the first checked record is a valid prefix; the failed and later records are absent");
        assertEquals("lattex: error: failed to write batch output to stdout after 1 complete record;"
            + " current record may be incomplete; no later records were emitted"
            + System.lineSeparator(), diagnostic);
        assertTrue(diagnostic.length() < 200,
            "the injected 10,000-character exception message must not reach stderr");
    }

    /// Marlow review 592, the uncovered CROSS-PRODUCT: a failing stdout while emitting the
    /// OVERSIZED-record error. Both halves were tested separately and neither caught this —
    /// the stdout-failure tests above use ordinary rendered records, and the oversized-record
    /// test in StreamingBatchTest writes to a healthy ByteArrayOutputStream.
    ///
    /// The bug that lived in the gap: the TooLongException arm wrote its terminal error
    /// record inline and never called checkError(), so a broken pipe there was swallowed.
    /// The process still exited 1 — from the oversize — while stderr stayed EMPTY, so the
    /// caller was told nothing about the delivery failure and the terminal record it was
    /// meant to trust could be absent or truncated. An exit code that is right for the wrong
    /// reason is the hardest kind of silence to notice.
    @Test
    void batchStdoutFailureWhileEmittingTheOversizedRecordStillReportsTheDeliveryFailure() {
        String oversized = "x".repeat(MathParser.MAX_SOURCE_LENGTH + 1);
        FailAfterBytesOutputStream failingOut = new FailAfterBytesOutputStream(0);
        ByteArrayOutputStream errBytes = new ByteArrayOutputStream();
        InputStream in = new ByteArrayInputStream((oversized + "\n").getBytes(StandardCharsets.UTF_8));

        int code = Main.run(new String[] {"--batch"}, in,
            new PrintStream(failingOut, false, StandardCharsets.UTF_8),
            new PrintStream(errBytes, true, StandardCharsets.UTF_8));

        String diagnostic = errBytes.toString(StandardCharsets.UTF_8);
        assertEquals(1, code, "a failed oversized-record delivery must fail the batch");
        assertEquals("lattex: error: failed to write batch output to stdout after 0 complete records;"
            + " current record may be incomplete; no later records were emitted"
            + System.lineSeparator(), diagnostic,
            "stderr must name the delivery failure, not stay silent because the exit code "
                + "already happened to be 1 for the oversize");
        assertTrue(diagnostic.length() < 200,
            "the bounded diagnostic must not carry the oversized record's content");
    }

    @Test
    void batchFlushFailureFailsBeforeClaimingTheRecordIsComplete() {
        FlushFailingOutputStream failingOut = new FlushFailingOutputStream();
        ByteArrayOutputStream errBytes = new ByteArrayOutputStream();
        InputStream in = new ByteArrayInputStream("x^2\n".getBytes(StandardCharsets.UTF_8));

        int code = Main.run(new String[] {"--batch"}, in,
            new PrintStream(failingOut, false, StandardCharsets.UTF_8),
            new PrintStream(errBytes, true, StandardCharsets.UTF_8));

        String diagnostic = errBytes.toString(StandardCharsets.UTF_8);
        assertEquals(1, code, "a failed record flush must fail the batch");
        assertTrue(failingOut.bytes().endsWith("\0"),
            "the injected failure must occur while flushing the fully written record");
        assertEquals("lattex: error: failed to write batch output to stdout after 0 complete records;"
            + " current record may be incomplete; no later records were emitted"
            + System.lineSeparator(), diagnostic);
        assertTrue(diagnostic.length() < 200,
            "the injected 10,000-character exception message must not reach stderr");
    }

    @Test
    void batchErrorRecordNeverHoldsItsOwnTerminator() {
        Result r = invokeStdin("x^2\n\\\0\ny^2\n", "--batch");
        assertEquals(1, r.code(), () -> "stderr: " + r.err());
        String[] recs = records(r.out());
        assertEquals(3, recs.length, "a NUL quoted by the message must not end the record");
        assertEquals(com.lattex.api.LatteX.render("x^2"), recs[0], "the record before is untouched");
        assertTrue(recs[1].startsWith("lattex: error:"), recs[1]);
        assertTrue(recs[1].contains("\\u0000"), "the NUL is named, not dropped: " + recs[1]);
        assertEquals(com.lattex.api.LatteX.render("y^2"), recs[2], "the record after stays in step");
    }

    @Test
    void batchKeepsOneCleanRecordForEveryC0CharacterAfterABackslash() {
        int errorsSeen = 0;
        for (char c = 0; c < 0x20; c++) {
            if (c == '\n') {
                continue; // the input delimiter of this mode
            }
            String name = String.format("U+%04X", (int) c);
            Result r = invokeStdin("x^2\n\\" + c + "q\ny^2\n", "--batch");
            String[] recs = records(r.out());
            assertEquals(3, recs.length, name + ": one record per input");
            assertTrue(recs[0].startsWith("<svg") && recs[2].startsWith("<svg"), name + ": siblings in step");
            assertTrue(!recs[1].isEmpty(), name + ": the record is not empty");
            if (recs[1].startsWith("<svg")) {
                continue; // a character LatteX accepts there
            }
            errorsSeen++;
            assertTrue(recs[1].chars().noneMatch(x -> x < 0x20 && x != '\n' && x != '\t'),
                name + ": no raw control character in the error record");
        }
        assertTrue(errorsSeen > 0, "at least one of them must reach the error path, or this proves nothing");
    }

    @Test
    void batchNullDelimiterSplitsOnNul() {
        Result r = invokeStdin("x^2\0\\frac{a}{b}", "--batch", "--null");
        assertEquals(0, r.code(), () -> "stderr: " + r.err());
        assertEquals(2, records(r.out()).length, "NUL-separated inputs -> two records");
    }

    @Test
    void nullDelimiterRequiresBatchBeforeReadingStdin() {
        InputStream unread = new InputStream() {
            @Override public int read() { throw new AssertionError("unexpected read"); }
            @Override public void close() { throw new AssertionError("unexpected close"); }
        };
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int code = Main.run(new String[] {"--null"}, unread,
            new PrintStream(out, true, StandardCharsets.UTF_8),
            new PrintStream(err, true, StandardCharsets.UTF_8));
        assertEquals(2, code);
        assertEquals(0, out.size());
        assertTrue(err.toString(StandardCharsets.UTF_8).contains("--null requires --batch"));
    }

    @Test
    void shortNullDelimiterCannotOverwriteSingleOutput(@TempDir Path dir) throws IOException {
        Path target = Files.writeString(dir.resolve("previous.svg"), "keep me");
        Result r = invoke("x^2", "-o", target.toString(), "-0");
        assertEquals("keep me", Files.readString(target));
        assertEquals(2, r.code());
        assertTrue(r.out().isEmpty());
        assertTrue(r.err().contains("--null requires --batch"));
    }

    @Test
    void delimiterCanPrecedeBatchAndOptionTerminatorKeepsNegativeZeroLiteral() {
        String multiline = "x^2\n+ y^2";
        String input = multiline + "\0\\frac{a}{b}\0";
        Result batch = invokeStdin(input, "-0", "--batch");
        assertEquals(0, batch.code(), batch.err());
        assertEquals(invokeStdin(input, "--batch", "--null"), batch);
        assertEquals(com.lattex.api.LatteX.render(multiline) + "\0"
            + com.lattex.api.LatteX.render("\\frac{a}{b}") + "\0", batch.out());
        assertEquals(com.lattex.api.LatteX.render("-0") + System.lineSeparator(), invoke("--", "-0").out());
    }

    @Test
    void checkingForAnOrphanDelimiterPreservesHelpVersionAndUsageErrors() {
        assertEquals(invoke("--help"), invoke("--null", "--help"));
        assertEquals(invoke("--version"), invoke("-0", "--version"));
        assertEquals(invoke("--bogus"), invoke("-0", "--bogus"));
        assertEquals(invoke("-o"), invoke("--null", "-o"));
    }

    @Test
    void nulBatchTerminatesEachRecordAndRecoversAfterAnError() {
        String input = "x^2\0\\frac{a}\0y^2\0";
        Result result = invokeStdin(input, "-0", "--batch");
        assertEquals(1, result.code());
        assertEquals(result, invokeStdin(input, "--batch", "--null"));
        assertEquals(invokeStdin(input.replace('\0', '\n'), "--batch"), result);
        String[] records = result.out().split("\0", -1);
        assertEquals(4, records.length);
        assertEquals(com.lattex.api.LatteX.render("x^2"), records[0]);
        assertTrue(records[1].startsWith("lattex: error:"), records[1]);
        assertEquals(com.lattex.api.LatteX.render("y^2"), records[2]);
        assertEquals("", records[3], "the last record must end with NUL");
    }

    @Test
    void batchRejectsOutputFile(@TempDir Path dir) {
        Result r = invokeStdin("x^2\n", "--batch", "-o", dir.resolve("x.svg").toString());
        assertEquals(2, r.code());
        assertTrue(r.err().contains("cannot be combined with --batch"));
    }

    @Test
    void batchRejectsPositionalExpression() {
        Result r = invokeStdin("x^2\n", "--batch", "y^2");
        assertEquals(2, r.code());
        assertTrue(r.err().contains("do not also pass an expression"));
    }

    @Test
    void batchWithEmptyStdinIsUsageError() {
        Result r = invokeStdin("   \n\n", "--batch");
        assertEquals(2, r.code());
        assertTrue(r.err().contains("no expressions"));
    }

    @Test
    void scaleAndColorFlagsReachTheRender() {
        // --color stamps the ink fill.
        assertTrue(invoke("--color", "#ff0000", "x").out().contains("fill=\"#ff0000\""),
            "--color should set the ink fill");
        // --scale grows the vector geometry (crisp, not a CSS zoom).
        double plain = svgWidth(invoke("x^2").out());
        double scaled = svgWidth(invoke("--scale", "2", "x^2").out());
        assertTrue(scaled > plain * 1.5,
            "--scale 2 width " + scaled + " should clearly exceed plain " + plain);
        // Bad or missing values fail loud (exit 2), never a stack trace.
        assertEquals(2, invoke("--scale", "abc", "x").code());
        assertEquals(2, invoke("--color", "notacolor", "x").code());
        assertEquals(2, invoke("--scale").code());
    }

    private static double svgWidth(String svg) {
        java.util.regex.Matcher m =
            java.util.regex.Pattern.compile("width=\"([0-9.]+)").matcher(svg);
        return m.find() ? Double.parseDouble(m.group(1)) : -1.0;
    }

    private static final class FlushFailingOutputStream extends OutputStream {
        private final ByteArrayOutputStream delegate = new ByteArrayOutputStream();

        @Override
        public void write(int value) {
            delegate.write(value);
        }

        @Override
        public void write(byte[] bytes, int offset, int length) {
            delegate.write(bytes, offset, length);
        }

        @Override
        public void flush() throws IOException {
            throw injectedFailure();
        }

        String bytes() {
            return delegate.toString(StandardCharsets.UTF_8);
        }
    }

    private static final class FailAfterBytesOutputStream extends OutputStream {
        private final ByteArrayOutputStream delegate = new ByteArrayOutputStream();
        private int remaining;

        FailAfterBytesOutputStream(int permittedBytes) {
            remaining = permittedBytes;
        }

        @Override
        public void write(int value) throws IOException {
            if (remaining == 0) {
                throw injectedFailure();
            }
            delegate.write(value);
            remaining--;
        }

        @Override
        public void write(byte[] bytes, int offset, int length) throws IOException {
            int accepted = Math.min(remaining, length);
            delegate.write(bytes, offset, accepted);
            remaining -= accepted;
            if (accepted != length) {
                throw injectedFailure();
            }
        }

        String bytes() {
            return delegate.toString(StandardCharsets.UTF_8);
        }
    }

    private static IOException injectedFailure() {
        return new IOException("injected output failure: " + "x".repeat(10_000));
    }
}
