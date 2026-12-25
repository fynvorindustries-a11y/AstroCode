package com.astrolauncher.ui;

import javafx.collections.ListChangeListener;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Labeled;

import java.util.Locale;
import java.util.Set;

/**
 * Walks the node tree (including nodes added later) and applies the two things JavaFX CSS cannot do:
 * {@link ValShape}'s rounded silhouettes, and {@code text-transform: uppercase} for the few classes below.
 */
public final class ValText {

    private ValText() {}

    private static final String WATCHED = "valtext.watched";
    private static final String UPPER = "valtext.upper";

    /** Only tiny badges stay in capitals: sentence case is quicker to read everywhere else. */
    private static final Set<String> UPPER_CLASSES = Set.of("cape-limited-badge");

    /** Uppercases everything under {@code root} now, and keeps doing so for nodes added later. */
    public static void watch(Node root) {
        if (root == null) return;
        visit(root);
    }

    private static void visit(Node n) {
        if (n instanceof Labeled l && wants(l)) upper(l);
        if (n instanceof javafx.scene.layout.Region r) ValShape.maybe(r);
        if (n instanceof Parent p) {
            if (!p.getProperties().containsKey(WATCHED)) {
                p.getProperties().put(WATCHED, Boolean.TRUE);
                p.getChildrenUnmodifiable().addListener((ListChangeListener<Node>) c -> {
                    while (c.next()) {
                        if (c.wasAdded()) for (Node added : c.getAddedSubList()) visit(added);
                    }
                });
            }
            for (Node child : p.getChildrenUnmodifiable()) visit(child);
        }
    }

    private static boolean wants(Labeled l) {
        for (String c : l.getStyleClass()) if (UPPER_CLASSES.contains(c)) return true;
        return false;
    }

    private static void upper(Labeled l) {
        apply(l);
        if (l.getProperties().containsKey(UPPER)) return;
        l.getProperties().put(UPPER, Boolean.TRUE);
        l.textProperty().addListener((o, was, now) -> apply(l));
        // style classes can be added after creation (e.g. play-page-cta) — nothing to do: "button" is already covered
    }

    private static void apply(Labeled l) {
        String t = l.getText();
        if (t == null || t.isEmpty()) return;
        String up = t.toUpperCase(Locale.ROOT);
        if (!up.equals(t)) l.setText(up); // idempotent, so the listener re-entering ends immediately
    }
}
