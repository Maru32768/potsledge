package dev.marulabs.potsledge.errorprone;

import com.google.errorprone.CompilationTestHelper;
import org.junit.jupiter.api.Test;

class PhysicsBoundaryTest {
    private final CompilationTestHelper helper = CompilationTestHelper.newInstance(PhysicsBoundary.class, getClass());

    @Test
    void evenUnusedImportsAreDependencies() {
        helper.addSourceLines("Level.java", "package net.minecraft.world;", "public class Level {}")
              .addSourceLines("Test.java",
                              "package dev.marulabs.potsledge.physics;",
                              "// BUG: Diagnostic contains: net.minecraft.world.Level",
                              "import net.minecraft.world.Level;",
                              "class Test {}")
              .doTest();
    }

    @Test
    void qualifiedNamesAndWildcardImportsInSubpackagesAreChecked() {
        helper.addSourceLines("Api.java", "package net.fabricmc;", "public class Api {}")
              .addSourceLines("Mixin.java", "package org.spongepowered.asm.mixin;", "public @interface Mixin {}")
              .addSourceLines("Axis.java", "package com.mojang.math;", "public class Axis {}")
              .addSourceLines("Test.java",
                              "package dev.marulabs.potsledge.physics.solver;",
                              "// BUG: Diagnostic contains: org.spongepowered.asm.mixin",
                              "import org.spongepowered.asm.mixin.*;",
                              "class Test {",
                              "  // BUG: Diagnostic contains: net.fabricmc.Api",
                              "  net.fabricmc.Api api;",
                              "  // BUG: Diagnostic contains: com.mojang.math.Axis",
                              "  com.mojang.math.Axis axis;",
                              "}")
              .doTest();
    }

    @Test
    void modAdaptersCannotHideGameDependencies() {
        helper.addSourceLines("Adapter.java", "package dev.marulabs.potsledge;", "public class Adapter {}")
              .addSourceLines("Driver.java",
                              "package dev.marulabs.potsledge.client;",
                              "public class Driver { public static int value; }")
              .addSourceLines("Test.java",
                              "package dev.marulabs.potsledge.physics;",
                              "// BUG: Diagnostic contains: dev.marulabs.potsledge.client.Driver",
                              "import static dev.marulabs.potsledge.client.Driver.value;",
                              "class Test {",
                              "  // BUG: Diagnostic contains: dev.marulabs.potsledge.Adapter",
                              "  dev.marulabs.potsledge.Adapter adapter;",
                              "}")
              .doTest();
    }

    @Test
    void membersAreCheckedEvenWhenTheReceiverTypeIsInferred() {
        helper.addSourceLines("Adapter.java",
                              "package dev.marulabs.potsledge.client;",
                              "public class Adapter { public int read() { return 1; } }")
              .addSourceLines("Bridge.java",
                              "package library;",
                              "public class Bridge {",
                              "  public static dev.marulabs.potsledge.client.Adapter adapter() { return null; }",
                              "}")
              .addSourceLines("Test.java",
                              "package dev.marulabs.potsledge.physics;",
                              "class Test {",
                              "  // BUG: Diagnostic contains: dev.marulabs.potsledge.client.Adapter",
                              "  int value = library.Bridge.adapter().read();",
                              "  // BUG: Diagnostic contains: dev.marulabs.potsledge.client.Adapter",
                              "  java.util.function.IntSupplier reader = library.Bridge.adapter()::read;",
                              "}")
              .doTest();
    }

    @Test
    void libraryMembersCannotLinkGameTypesThroughDescriptorsOrInferredCasts() {
        helper.addSourceLines("Level.java", "package net.minecraft.world;", "public class Level {}")
              .addSourceLines("Bridge.java",
                              "package library;",
                              "import net.minecraft.world.Level;",
                              "public class Bridge {",
                              "  public Bridge(Level level) {}",
                              "  public static Level[][] field;",
                              "  public static Level one() { return null; }",
                              "  public static void accept(Level[] values) {}",
                              "  public static java.util.List<Level> levels() { return null; }",
                              "  public static void accept(int value) {}",
                              "}")
              .addSourceLines("Test.java",
                              "package dev.marulabs.potsledge.physics;",
                              "import library.Bridge;",
                              "class Test {",
                              "  // BUG: Diagnostic contains: net.minecraft.world.Level",
                              "  Object field = Bridge.field;",
                              "  // BUG: Diagnostic contains: net.minecraft.world.Level",
                              "  Object value = Bridge.one();",
                              "  // BUG: Diagnostic contains: net.minecraft.world.Level",
                              "  Object instance = new Bridge(null);",
                              "  // BUG: Diagnostic contains: net.minecraft.world.Level",
                              "  java.util.function.Supplier<Object> supplier = Bridge::one;",
                              "  void receive() {",
                              "    // BUG: Diagnostic contains: net.minecraft.world.Level",
                              "    Bridge.accept(null);",
                              "    // BUG: Diagnostic contains: net.minecraft.world.Level",
                              "    var first = Bridge.levels().get(0);",
                              "    Bridge.accept(1);",
                              "  }",
                              "}")
              .doTest();
    }

    @Test
    void implicitLoopVariablesAndFunctionalSignaturesCanStillLinkGameTypes() {
        helper.addSourceLines("Level.java", "package net.minecraft.world;", "public class Level {}")
              .addSourceLines("Bridge.java",
                              "package library;",
                              "public class Bridge {",
                              "  public static java.util.List<net.minecraft.world.Level> levels() { return null; }",
                              "  public static void get(java.util.function.Supplier<net.minecraft.world.Level> supplier) {}",
                              "}")
              .addSourceLines("Test.java",
                              "package dev.marulabs.potsledge.physics;",
                              "import library.Bridge;",
                              "class Test {",
                              "  int count() {",
                              "    int count = 0;",
                              "    // BUG: Diagnostic contains: net.minecraft.world.Level",
                              "    for (var unused : Bridge.levels()) { count++; }",
                              "    // BUG: Diagnostic contains: net.minecraft.world.Level",
                              "    Bridge.levels().forEach(unused -> System.out.println(1));",
                              "    // BUG: Diagnostic contains: net.minecraft.world.Level",
                              "    Bridge.levels().forEach(System.out::println);",
                              "    // BUG: Diagnostic contains: net.minecraft.world.Level",
                              "    Bridge.get(() -> null);",
                              "    for (Object value : Bridge.levels()) { System.out.println(value); }",
                              "    Bridge.levels().forEach((Object value) -> System.out.println(value));",
                              "    return count;",
                              "  }",
                              "}")
              .doTest();
    }

    @Test
    void emptyGenericVarargsStillCreateAnArrayAtTheCallSite() {
        helper.addSourceLines("Level.java", "package net.minecraft.world;", "public class Level {}")
              .addSourceLines("Bridge.java",
                              "package library;",
                              "import java.util.List;",
                              "import net.minecraft.world.Level;",
                              "public class Bridge {",
                              "  public static List<Level> levels() { return null; }",
                              "  @SafeVarargs public static <T> void consume(List<T> list, T... rest) {}",
                              "  @SafeVarargs public <T> Bridge(List<T> list, T... rest) {}",
                              "  public static void register(java.util.function.Consumer<List<Level>> action) {}",
                              "}")
              .addSourceLines("Test.java",
                              "package dev.marulabs.potsledge.physics;",
                              "import library.Bridge;",
                              "class Test {",
                              "  void call() {",
                              "    // BUG: Diagnostic contains: net.minecraft.world.Level",
                              "    Bridge.consume(Bridge.levels());",
                              "    // BUG: Diagnostic contains: net.minecraft.world.Level",
                              "    new Bridge(Bridge.levels());",
                              "    // BUG: Diagnostic contains: net.minecraft.world.Level",
                              "    Bridge.register(Bridge::consume);",
                              "    Bridge.consume(java.util.List.of(1));",
                              "    new Bridge(java.util.List.of(1));",
                              "  }",
                              "}")
              .doTest();
    }

    @Test
    void inferredWildcardCastsCanLinkAGameClass() {
        helper.addSourceLines("Level.java",
                              "package net.minecraft.world;",
                              "public abstract class Level implements AutoCloseable {}")
              .addSourceLines("Bridge.java",
                              "package library;",
                              "import java.util.List;",
                              "import net.minecraft.world.Level;",
                              "public class Bridge {",
                              "  public static List<? extends Level> worlds() { return null; }",
                              "  public static List<? super Level> others() { return null; }",
                              "}")
              .addSourceLines("Test.java",
                              "package dev.marulabs.potsledge.physics;",
                              "import library.Bridge;",
                              "class Test {",
                              "  void call() throws Exception {",
                              "    // BUG: Diagnostic contains: net.minecraft.world.Level",
                              "    Bridge.worlds().get(0).close();",
                              "    Object o = Bridge.others().get(0);",
                              "  }",
                              "}")
              .doTest();
    }

    @Test
    void physicsAndLibraryTypesAreAllowedAndTextIsIgnored() {
        helper.addSourceLines("Gson.java", "package com.google.gson;", "public class Gson {}")
              .addSourceLines("Nullable.java", "package org.jetbrains.annotations;", "public @interface Nullable {}")
              .addSourceLines("Solver.java", "package dev.marulabs.potsledge.physics.solver;", "public class Solver {}")
              .addSourceLines("Game.java", "package net.minecraft;", "public class Game {}")
              .addSourceLines("Client.java",
                              "package dev.marulabs.potsledge.physicsclient;",
                              "class Client { net.minecraft.Game game; }")
              .addSourceLines("Test.java",
                              "package dev.marulabs.potsledge.physics;",
                              "import java.util.List;",
                              "import com.google.gson.Gson;",
                              "import dev.marulabs.potsledge.physics.solver.Solver;",
                              "import org.jetbrains.annotations.Nullable;",
                              "class Test {",
                              "  @Nullable List<Solver> solvers; Gson gson;",
                              "  String text = \"net.minecraft.Game\"; // net.fabricmc.Api",
                              "}")
              .doTest();
    }
}
