package dev.marulabs.format;

import com.sun.source.tree.BlockTree;
import com.sun.source.tree.DoWhileLoopTree;
import com.sun.source.tree.EnhancedForLoopTree;
import com.sun.source.tree.ForLoopTree;
import com.sun.source.tree.IfTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.WhileLoopTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreeScanner;
import com.sun.source.util.Trees;

import javax.tools.Diagnostic;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class JavaBraces {
    private JavaBraces() {
    }

    public static String apply(String source) throws IOException {
        var file = new SimpleJavaFileObject(URI.create("string:///Source.java"), JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return source;
            }
        };
        var compiler = ToolProvider.getSystemJavaCompiler();
        try (var files = compiler.getStandardFileManager(null, null, null)) {
            var task = (JavacTask) compiler.getTask(null, files, diagnostic -> {
                if (diagnostic.getKind() == Diagnostic.Kind.ERROR) {
                    throw new IllegalArgumentException(diagnostic.toString());
                }
            }, List.of("-proc:none"), null, List.of(file));
            var unit = task.parse()
                           .iterator()
                           .next();
            var positions = Trees.instance(task)
                                 .getSourcePositions();
            record Edit(int position, char brace) {
            }
            var edits = new ArrayList<Edit>();
            new TreeScanner<Void, Tree>() {
                @Override
                public Void scan(Tree tree, Tree parent) {
                    if (tree != null && !(tree instanceof BlockTree) && isBody(tree, parent)) {
                        edits.add(new Edit((int) positions.getStartPosition(unit, tree), '{'));
                        edits.add(new Edit((int) positions.getEndPosition(unit, tree), '}'));
                    }
                    return super.scan(tree, tree);
                }
            }.scan(unit, null);
            // Reprinting javac's tree would discard comments. Insert backwards to keep nested offsets valid.
            edits.sort(Comparator.comparingInt(Edit::position)
                                 .reversed());
            var result = new StringBuilder(source);
            for (var edit : edits) {
                result.insert(edit.position(), edit.brace());
            }
            return result.toString();
        }
    }

    private static boolean isBody(Tree tree, Tree parent) {
        return switch (parent) {
            case IfTree branch ->
                branch.getThenStatement() == tree || (branch.getElseStatement() == tree && !(tree instanceof IfTree));
            case ForLoopTree loop -> loop.getStatement() == tree;
            case EnhancedForLoopTree loop -> loop.getStatement() == tree;
            case WhileLoopTree loop -> loop.getStatement() == tree;
            case DoWhileLoopTree loop -> loop.getStatement() == tree;
            case null, default -> false;
        };
    }
}
