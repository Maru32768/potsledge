package dev.marulabs.format;

import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JavaBracesTest {
    @Test
    void keepsElseWithTheNearestIfAndPreservesElseIfChains() throws IOException {
        check("if (a) if (b) f(); else if (c) g(); else h();", "if (a) {if (b) {f();} else if (c) {g();} else {h();}}");
    }

    @Test
    void wrapsOnlyLoopBodies() throws IOException {
        check("for (int i = 0; i < 3; i++) for (var x : xs) while (a) do f(); while (b);",
              "for (int i = 0; i < 3; i++) {for (var x : xs) {while (a) {do {f();} while (b);}}}");
    }

    @Test
    void leavesCommentsStringsAndExistingBlocksAlone() throws IOException {
        String body = "/* if (x) f(); */ if (a) { log(\"else f();\"); } // while (b) g();\n";
        check(body, body);
    }

    @Test
    void rejectsInvalidSource() {
        assertThrows(RuntimeException.class, () -> JavaBraces.apply("class X { void run() { if (a) } }"));
    }

    private static void check(String before, String after) throws IOException {
        String expected = "class X { void run() { " + after + " } }";
        assertEquals(expected, JavaBraces.apply("class X { void run() { " + before + " } }"));
        assertEquals(expected, JavaBraces.apply(expected));
    }
}
