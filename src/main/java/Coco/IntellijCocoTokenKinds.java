package Coco;

import org.jetbrains.annotations.NotNull;

import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;

/**
 * Determines the constants of the generated enum TokenKind with the code of Coco/R, so that they always match.
 */
public final class IntellijCocoTokenKinds {
    private IntellijCocoTokenKinds() {
    }

    /**
     * @param terminals the names of tokens, and literals in double quotes, in the order of the grammar
     * @param pragmas   the names of pragmas in the order of the grammar
     */
    @NotNull
    public static List<String> getNames(@NotNull Collection<String> terminals, @NotNull Collection<String> pragmas) {
        final Parser parser = new Parser(null);
        // needed to report invalid escape sequences, which are irrelevant here
        parser.t = new Token();
        parser.errors = new Errors() {
            @Override
            protected void printMsg(int line, int column, String message) {
            }
        };

        final Tab tab = new Tab(parser);
        terminals.forEach(name -> tab.newSym(NodeType.TERMINAL, name, 0));
        pragmas.forEach(name -> tab.newSym(NodeType.PRAGMA, name, 0));
        tab.noSym = tab.newSym(NodeType.TERMINAL, "???", 0);
        tab.assignKindNames();
        return Stream.concat(tab.terminals.stream(), tab.pragmas.stream()).map(symbol -> symbol.kindName).toList();
    }
}
