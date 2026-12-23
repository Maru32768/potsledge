package dev.marulabs.potsledge.errorprone;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.TreeScanner;
import com.sun.tools.javac.code.Symbol;

@BugPattern(summary = "Keep physics independent of Minecraft, Fabric and mod adapters", severity = BugPattern.SeverityLevel.ERROR)
public final class PhysicsBoundary extends BugChecker implements BugChecker.CompilationUnitTreeMatcher {
    private static final String MOD = "dev.marulabs.potsledge";
    private static final String PHYSICS = MOD + ".physics";

    private static boolean within(String name, String root) {
        return name.equals(root) || name.startsWith(root + ".");
    }

    private static boolean forbidden(String name) {
        return within(name, "net.minecraft") || within(name, "com.mojang") || within(name, "net.fabricmc")
                || within(name, "org.spongepowered") || (within(name, MOD) && !within(name, PHYSICS));
    }

    @Override
    public Description matchCompilationUnit(CompilationUnitTree tree, VisitorState state) {
        if (tree.getPackageName() == null || !within(tree.getPackageName()
                                                         .toString(),
                                                     PHYSICS)) {
            return Description.NO_MATCH;
        }
        new TreeScanner<Void, Void>() {
            @Override
            public Void visitIdentifier(IdentifierTree node, Void unused) {
                check(node);
                return null;
            }

            @Override
            public Void visitMemberSelect(MemberSelectTree node, Void unused) {
                if (ASTHelpers.getSymbol(node) instanceof Symbol.PackageSymbol) {
                    return null;
                }
                if (node.getIdentifier()
                        .contentEquals("*")) {
                    check(node.getExpression());
                    return null;
                }
                return check(node) ? null : super.visitMemberSelect(node, unused);
            }

            @Override
            public Void visitMemberReference(MemberReferenceTree node, Void unused) {
                return check(node) ? null : super.visitMemberReference(node, unused);
            }

            private boolean check(Tree node) {
                Symbol symbol = ASTHelpers.getSymbol(node);
                if (symbol == null || symbol.packge() == null || !forbidden(symbol.packge()
                                                                                  .getQualifiedName()
                                                                                  .toString())) {
                    return false;
                }
                String dependency = symbol instanceof Symbol.PackageSymbol ? symbol.toString() : symbol.enclClass()
                                                                                                       .getQualifiedName()
                                                                                                       .toString();
                state.reportMatch(buildDescription(node).setMessage(dependency + " is forbidden: " + PHYSICS
                        + " must remain free of Minecraft, Fabric, and mod-adapter dependencies.")
                                                        .build());
                return true;
            }
        }.scan(tree, null);
        return Description.NO_MATCH;
    }
}
