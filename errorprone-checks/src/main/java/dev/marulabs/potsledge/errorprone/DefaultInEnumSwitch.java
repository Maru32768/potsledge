package dev.marulabs.potsledge.errorprone;

import com.google.errorprone.BugPattern;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.matchers.Description;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.CaseTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.PatternCaseLabelTree;
import com.sun.source.tree.SwitchExpressionTree;
import com.sun.source.tree.SwitchTree;
import com.sun.tools.javac.code.Type;

import javax.lang.model.element.ElementKind;
import java.util.List;

/**
 * Rejects a catch-all in a switch on an enum. Without one, Error Prone's {@code MissingCasesInEnumSwitch}
 * reports a switch statement that misses a constant, and javac a switch expression, so a constant added later cannot
 * slip into a branch written for the others.
 */
@BugPattern(summary = "List every enum constant explicitly without a default or an unconditional pattern", severity = BugPattern.SeverityLevel.ERROR)
public final class DefaultInEnumSwitch extends BugChecker implements BugChecker.SwitchTreeMatcher, BugChecker.SwitchExpressionTreeMatcher {
    @Override
    public Description matchSwitch(SwitchTree tree, VisitorState state) {
        return match(tree.getExpression(), tree.getCases(), state);
    }

    @Override
    public Description matchSwitchExpression(SwitchExpressionTree tree, VisitorState state) {
        return match(tree.getExpression(), tree.getCases(), state);
    }

    private Description match(ExpressionTree selector, List<? extends CaseTree> cases, VisitorState state) {
        Type type = ASTHelpers.getType(selector);
        if (type == null || state.getTypes()
                                 .erasure(type)
                                 .asElement()
                                 .getKind() != ElementKind.ENUM) {
            return Description.NO_MATCH;
        }
        for (CaseTree caseTree : cases) {
            var guard = caseTree.getGuard();
            boolean catchAll = (guard == null || Boolean.TRUE.equals(ASTHelpers.constValue(guard, Boolean.class)))
                    && caseTree.getLabels()
                               .stream()
                               .anyMatch(PatternCaseLabelTree.class::isInstance);
            if (ASTHelpers.isSwitchDefault(caseTree) || catchAll) {
                return describeMatch(caseTree);
            }
        }
        return Description.NO_MATCH;
    }
}
