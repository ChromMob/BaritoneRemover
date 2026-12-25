package me.chrommob.baritoneremover.checks.inter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class Utils {
    public static List<Integer> computePattern(List<Integer> indexes) {
        if (indexes == null || indexes.size() < 2) {
            return Collections.emptyList();
        }
        List<Integer> pattern = new ArrayList<>(indexes.size() - 1);
        for (int i = 1; i < indexes.size(); i++) {
            pattern.add(indexes.get(i) - indexes.get(i - 1));
        }
        return pattern;
    }
}
