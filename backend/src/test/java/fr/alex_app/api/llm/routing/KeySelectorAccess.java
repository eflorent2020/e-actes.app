package fr.alex_app.api.llm.routing;

import java.util.List;

/** Opens KeySelector's pure helper to tests of other packages. */
public final class KeySelectorAccess {

    private KeySelectorAccess() {
    }

    public static <T> List<T> rotate(List<T> list, int start) {
        return KeySelector.rotate(list, start);
    }
}
