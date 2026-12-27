package dev.marulabs.potsledge.errorprone;

import com.google.errorprone.CompilationTestHelper;
import org.junit.jupiter.api.Test;

class DefaultInEnumSwitchTest {
    private final CompilationTestHelper helper = CompilationTestHelper.newInstance(DefaultInEnumSwitch.class,
                                                                                   getClass());

    @Test
    void a_default_in_an_enum_switch_statement_is_reported() {
        helper.addSourceLines("Test.java",
                              "class Test {",
                              "  enum Kind { A, B, C }",
                              "  int of(Kind kind) {",
                              "    switch (kind) {",
                              "      case A:",
                              "        return 1;",
                              "      // BUG: Diagnostic contains: DefaultInEnumSwitch",
                              "      default:",
                              "        return 2;",
                              "    }",
                              "  }",
                              "}")
              .doTest();
    }

    @Test
    void a_default_in_an_enum_switch_expression_is_reported() {
        helper.addSourceLines("Test.java",
                              "class Test {",
                              "  enum Kind { A, B }",
                              "  int of(Kind kind) {",
                              "    return switch (kind) {",
                              "      case A -> 1;",
                              "      // BUG: Diagnostic contains: DefaultInEnumSwitch",
                              "      default -> 2;",
                              "    };",
                              "  }",
                              "}")
              .doTest();
    }

    @Test
    void every_constant_without_a_default_and_a_switch_on_a_string_pass() {
        helper.addSourceLines("Test.java",
                              "class Test {",
                              "  enum Kind { A, B }",
                              "  int of(Kind kind) {",
                              "    switch (kind) {",
                              "      case A:",
                              "        return 1;",
                              "      case B:",
                              "        return 2;",
                              "    }",
                              "    throw new AssertionError(kind);",
                              "  }",
                              "  int of(String name) {",
                              "    switch (name) {",
                              "      case \"a\":",
                              "        return 1;",
                              "      default:",
                              "        return 2;",
                              "    }",
                              "  }",
                              "}")
              .doTest();
    }

    @Test
    void aCombinedNullAndDefaultLabelStillCatchesFutureConstants() {
        helper.addSourceLines("Test.java",
                              "class Test {",
                              "  enum Kind { A, B }",
                              "  int of(Kind kind) {",
                              "    return switch (kind) {",
                              "      case A -> 1;",
                              "      // BUG: Diagnostic contains: DefaultInEnumSwitch",
                              "      case null, default -> 2;",
                              "    };",
                              "  }",
                              "}")
              .doTest();
    }

    @Test
    void unconditionalPatternsCanAlsoCatchFutureConstants() {
        helper.addSourceLines("Test.java",
                              "enum Kind { A, B }",
                              "class Test {",
                              "  void statement(Kind kind) {",
                              "    switch (kind) {",
                              "      case A -> {}",
                              "      // BUG: Diagnostic contains: DefaultInEnumSwitch",
                              "      case Kind rest -> {}",
                              "    }",
                              "  }",
                              "  int expression(Kind kind) {",
                              "    return switch (kind) {",
                              "      case A -> 1;",
                              "      // BUG: Diagnostic contains: DefaultInEnumSwitch",
                              "      case Object rest when true -> 2;",
                              "    };",
                              "  }",
                              "}")
              .doTest();
    }

    @Test
    void aTypeParameterBoundedByAnEnumCannotHideItsDefault() {
        helper.addSourceLines("Test.java",
                              "enum Kind { A, B }",
                              "class Test {",
                              "  <T extends Kind> int choose(T kind) {",
                              "    return switch (kind) {",
                              "      case null -> 0;",
                              "      // BUG: Diagnostic contains: DefaultInEnumSwitch",
                              "      default -> 1;",
                              "    };",
                              "  }",
                              "}")
              .doTest();
    }

    @Test
    void guardedPatternsAndNullStillRequireEveryConstant() {
        helper.addSourceLines("Test.java",
                              "enum Kind { A, B }",
                              "class Test {",
                              "  int expression(Kind kind, boolean enabled) {",
                              "    return switch (kind) {",
                              "      case null -> -1;",
                              "      case Kind value when enabled -> 0;",
                              "      case A -> 1;",
                              "      case B -> 2;",
                              "    };",
                              "  }",
                              "}")
              .doTest();
    }

    @Test
    void exhaustiveEnumAndNonEnumExpressionsPass() {
        helper.addSourceLines("Test.java",
                              "class Test {",
                              "  enum Kind { A, B }",
                              "  int of(Kind kind) {",
                              "    return switch (kind) { case A -> 1; case B -> 2; };",
                              "  }",
                              "  int of(int n) {",
                              "    return switch (n) { case 1 -> 1; default -> 2; };",
                              "  }",
                              "}")
              .doTest();
    }
}
