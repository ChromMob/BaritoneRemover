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

    public static GraphResult getGraph(List<Double> values) {
        if (values == null || values.isEmpty()) {
            return new GraphResult(0, 0);
        }
        double largest = 0;

        for (double value : values) {
            if (value > largest)
                largest = value;
        }
        if (largest <= 0.0) {
            return new GraphResult(0, values.size());
        }

        int GRAPH_HEIGHT = 2;
        int positives = 0, negatives = 0;

        for (int i = GRAPH_HEIGHT - 1; i > 0; i -= 1) {

            for (double index : values) {
                double value = GRAPH_HEIGHT * index / largest;

                if (value > i && value < i + 1) {
                    ++positives;
                } else {
                    ++negatives;
                }
            }
        }

        return new GraphResult(positives, negatives);
    }

}

