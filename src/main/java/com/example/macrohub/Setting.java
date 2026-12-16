package com.example.macrohub;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/** One row in a macro's settings panel. */
public abstract class Setting {
    public final String name, tip;

    protected Setting(String name, String tip) {
        this.name = name;
        this.tip = tip == null ? "" : tip;
    }

    /** On / off. */
    public static final class Toggle extends Setting {
        public final BooleanSupplier get;
        public final Consumer<Boolean> set;

        public Toggle(String name, String tip, BooleanSupplier get, Consumer<Boolean> set) {
            super(name, tip);
            this.get = get;
            this.set = set;
        }
    }

    /** A whole number between min and max, changed with - / + (shift: steps of 10). */
    public static final class Number extends Setting {
        public final int min, max, step;
        public final String unit;
        public final IntSupplier get;
        public final IntConsumer set;

        public Number(String name, String tip, int min, int max, int step, String unit, IntSupplier get, IntConsumer set) {
            super(name, tip);
            this.min = min;
            this.max = max;
            this.step = step;
            this.unit = unit == null ? "" : unit;
            this.get = get;
            this.set = set;
        }
    }

    /** One of several options; clicking cycles (right-click / shift goes back). */
    public static final class Choice extends Setting {
        public final List<String> options;
        public final Supplier<String> get;
        public final Consumer<String> set;

        public Choice(String name, String tip, List<String> options, Supplier<String> get, Consumer<String> set) {
            super(name, tip);
            this.options = options;
            this.get = get;
            this.set = set;
        }
    }

    /** A button that does something (set a point, open a screen...). */
    public static final class Action extends Setting {
        public final Runnable run;

        public Action(String name, String tip, Runnable run) {
            super(name, tip);
            this.run = run;
        }
    }

    /** Free text (a text box). */
    public static final class Text extends Setting {
        public final Supplier<String> get;
        public final Consumer<String> set;

        public Text(String name, String tip, Supplier<String> get, Consumer<String> set) {
            super(name, tip);
            this.get = get;
            this.set = set;
        }
    }

    /** A line of text (live). */
    public static final class Info extends Setting {
        public final Supplier<String> text;

        public Info(Supplier<String> text) {
            super("", "");
            this.text = text;
        }
    }
}
