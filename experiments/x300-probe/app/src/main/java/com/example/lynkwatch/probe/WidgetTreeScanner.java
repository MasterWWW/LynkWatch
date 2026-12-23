package com.example.lynkwatch.probe;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

final class WidgetTreeScanner {
    private static final int MAX_VIEWS = 300;

    private WidgetTreeScanner() {
    }

    static Result scan(View root) {
        Result result = new Result();
        visit(root, result, 0);
        result.readable = result.textViews > 0;
        return result;
    }

    private static void visit(View view, Result result, int depth) {
        if (view == null || result.visited >= MAX_VIEWS || depth > 20) {
            return;
        }
        result.visited++;
        if (view instanceof TextView) {
            result.textViews++;
            TextView textView = (TextView) view;
            result.mask |= FieldClassifier.classify(textView.getText());
            result.mask |= FieldClassifier.classify(textView.getContentDescription());
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                visit(group.getChildAt(index), result, depth + 1);
            }
        }
    }

    static final class Result {
        int visited;
        int textViews;
        int mask;
        boolean readable;
    }
}
