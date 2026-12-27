package dev.marulabs.potsledge.errorprone;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreeScanner;
import com.sun.tools.javac.code.Symbol;
import com.sun.tools.javac.code.Type;
import com.sun.tools.javac.tree.JCTree;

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

    private static boolean forbiddenPackage(Symbol symbol) {
        var owner = symbol.packge();
        return owner != null && forbidden(owner.getQualifiedName()
                                               .toString());
    }

    private static Symbol forbiddenType(Type type) {
        while (type instanceof Type.ArrayType array) {
            type = array.elemtype;
        }
        return type instanceof Type.ClassType && forbiddenPackage(type.tsym) ? type.tsym : null;
    }

    private static Symbol forbiddenSignature(Type signature) {
        for (Type parameter : signature.getParameterTypes()) {
            Symbol argument = forbiddenType(parameter);
            if (argument != null) {
                return argument;
            }
        }
        return forbiddenType(signature.getReturnType());
    }

    private static Symbol dependency(Tree node, VisitorState state) {
        // Even zero trailing arguments make javac allocate an array of the inferred element type.
        Type element = switch (node) {
            case JCTree.JCMethodInvocation call -> call.varargsElement;
            case JCTree.JCNewClass constructor -> constructor.varargsElement;
            case JCTree.JCMemberReference reference -> reference.varargsElement;
            default -> null;
        };
        if (element != null) {
            Symbol dependency = forbiddenType(state.getTypes()
                                                   .erasure(element));
            if (dependency != null) {
                return dependency;
            }
        }
        if (node instanceof LambdaExpressionTree || node instanceof MemberReferenceTree) {
            // The bootstrap method links the instantiated functional signature as well as the implementation.
            Type target = ASTHelpers.getType(node);
            var types = state.getTypes();
            if (target != null && types.isFunctionalInterface(target)) {
                Symbol dependency = forbiddenSignature(types.erasure(types.findDescriptorType(target)));
                if (dependency != null) {
                    return dependency;
                }
            }
        }
        Symbol symbol = ASTHelpers.getSymbol(node);
        if (symbol == null || forbiddenPackage(symbol)) {
            return symbol;
        }
        if (!(symbol instanceof Symbol.MethodSymbol) && !(symbol instanceof Symbol.VarSymbol)) {
            return null;
        }
        // A call can link a forbidden descriptor or insert a cast to an inferred type.
        Type expression = ASTHelpers.getType(node);
        Symbol inferred = expression == null ? null : forbiddenType(state.getTypes()
                                                                         .erasure(expression));
        if (inferred != null) {
            return inferred;
        }
        Type signature = symbol.erasure(state.getTypes());
        return symbol instanceof Symbol.MethodSymbol ? forbiddenSignature(signature) : forbiddenType(signature);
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

            @Override
            public Void visitLambdaExpression(LambdaExpressionTree node, Void unused) {
                return check(node) ? null : super.visitLambdaExpression(node, unused);
            }

            // Even an unused enhanced-for variable can require a cast to its inferred type.
            @Override
            public Void visitVariable(VariableTree node, Void unused) {
                return check(node) ? null : super.visitVariable(node, unused);
            }

            @Override
            public Void visitMethodInvocation(MethodInvocationTree node, Void unused) {
                return check(node) ? null : super.visitMethodInvocation(node, unused);
            }

            @Override
            public Void visitNewClass(NewClassTree node, Void unused) {
                return check(node) ? null : super.visitNewClass(node, unused);
            }

            private boolean check(Tree node) {
                Symbol symbol = dependency(node, state);
                if (symbol == null) {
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
