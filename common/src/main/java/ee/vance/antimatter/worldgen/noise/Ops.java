package ee.vance.antimatter.worldgen.noise;

import java.util.Arrays;
import net.minecraft.world.level.levelgen.densityfunction.op.BinaryFunction;
import net.minecraft.world.level.levelgen.densityfunction.op.UnaryFunction;

/** The arithmetic of density functions, on values and on bounds. Rounding goes the same way for bounds as for values, so a bound worked out with the same operations holds. */
final class Ops {
    private static final float INFINITY = Float.POSITIVE_INFINITY;

    static final class Unary extends Node {
        final UnaryFunction.Type type;
        final Node input;

        Unary(UnaryFunction.Type type, Node input) {
            this.type = type;
            this.input = input;
            this.cost = input.cost;
            float[] b = limits(type, input.always0, input.always1);
            this.always0 = b[0];
            this.always1 = b[1];
        }

        static float squeeze(float v) {
            float c = Math.min(1.0F, Math.max(v, -1.0F));
            return c / 2.0F - c * c * c / 24.0F;
        }

        static float cube(float v) {
            return v * v * v;
        }

        static float[] limits(UnaryFunction.Type type, float a, float b) {
            float low = -INFINITY, high = INFINITY;
            switch (type) {
                case ABS -> {
                    high = Math.max(Math.abs(a), Math.abs(b));
                    low = a <= 0 && b >= 0 ? 0 : Math.min(Math.abs(a), Math.abs(b));
                }
                case SQUARE -> {
                    high = Math.max(a * a, b * b);
                    low = a <= 0 && b >= 0 ? 0 : Math.min(a * a, b * b);
                }
                case CUBE -> {
                    low = cube(a);
                    high = cube(b);
                }
                case HALF_NEGATIVE -> {
                    low = a > 0 ? a : a * 0.5F;
                    high = b > 0 ? b : b * 0.5F;
                }
                case QUARTER_NEGATIVE -> {
                    low = a > 0 ? a : a * 0.25F;
                    high = b > 0 ? b : b * 0.25F;
                }
                case NEGATE -> {
                    low = -b;
                    high = -a;
                }
                case SQUEEZE -> {   // rises everywhere; the four roundings move a value by less than a millionth of itself
                    low = squeeze(a);
                    high = squeeze(b);
                    low -= Math.abs(low) * 1.0E-6F;
                    high += Math.abs(high) * 1.0E-6F;
                }
                case SIGN -> {
                    low = Math.signum(a);
                    high = Math.signum(b);
                }
                default -> { }
            }
            return new float[] {low, high};
        }

        @Override
        void bounds(Grid g, long rows, long sign) {
            this.input.bounds(g, rows, this.type == UnaryFunction.Type.SQUEEZE ? sign : 0);
            for (; rows != 0; rows &= rows - 1) {
                int k = Long.numberOfTrailingZeros(rows);
                float a = this.input.low(g, k), b = this.input.high(g, k);
                float low, high;
                switch (this.type) {   // the frequent ones without an array
                    case ABS -> {
                        float p = Math.abs(a), q = Math.abs(b);
                        high = Math.max(p, q);
                        low = a <= 0 && b >= 0 ? 0 : Math.min(p, q);
                    }
                    case SQUEEZE -> {
                        low = squeeze(a);
                        high = squeeze(b);
                        low -= Math.abs(low) * 1.0E-6F;
                        high += Math.abs(high) * 1.0E-6F;
                    }
                    default -> {
                        float[] l = limits(this.type, a, b);
                        low = l[0];
                        high = l[1];
                    }
                }
                this.set(g, k, low, high);
            }
        }

        @Override
        void eval(Grid g, long rows, float[] out) {
            this.input.eval(g, rows, out);
            int n = g.size;
            switch (this.type) {
                case ABS -> {
                    for (int i = 0; i < n; i++) out[i] = Math.abs(out[i]);
                }
                case SQUARE -> {
                    for (int i = 0; i < n; i++) out[i] = out[i] * out[i];
                }
                case CUBE -> {
                    for (int i = 0; i < n; i++) out[i] = out[i] * out[i] * out[i];
                }
                case SQRT -> {
                    for (int i = 0; i < n; i++) out[i] = net.minecraft.util.Mth.sqrt(out[i]);
                }
                case HALF_NEGATIVE -> {
                    for (int i = 0; i < n; i++) out[i] = out[i] > 0.0F ? out[i] : out[i] * 0.5F;
                }
                case QUARTER_NEGATIVE -> {
                    for (int i = 0; i < n; i++) out[i] = out[i] > 0.0F ? out[i] : out[i] * 0.25F;
                }
                case RECIPROCAL -> {
                    for (int i = 0; i < n; i++) out[i] = 1.0F / out[i];
                }
                case NEGATE -> {
                    for (int i = 0; i < n; i++) out[i] = -out[i];
                }
                case SQUEEZE -> {
                    for (int i = 0; i < n; i++) {
                        float c = Math.min(1.0F, Math.max(out[i], -1.0F));
                        out[i] = c / 2.0F - c * c * c / 24.0F;
                    }
                }
                case LOG -> {
                    for (int i = 0; i < n; i++) out[i] = (float) Math.log(out[i]);
                }
                case SIGN -> {
                    for (int i = 0; i < n; i++) out[i] = Math.signum(out[i]);
                }
            }
        }
    }

    /** value op constant (add, multiply, lowest, highest), or constant op value. */
    static final class WithConstant extends Node {
        final BinaryFunction.Type type;
        final Node input;
        final float value;
        /** constant - value, constant / value */
        final boolean turned;

        WithConstant(BinaryFunction.Type type, Node input, float value, boolean turned) {
            this.type = type;
            this.input = input;
            this.value = value;
            this.turned = turned;
            this.cost = input.cost;
            this.always0 = Math.min(this.one(input.always0), this.one(input.always1));
            this.always1 = Math.max(this.one(input.always0), this.one(input.always1));
            if (type == BinaryFunction.Type.DIV || Float.isNaN(this.always0) || Float.isNaN(this.always1)) {
                this.always0 = -INFINITY;
                this.always1 = INFINITY;
            }
        }

        private float one(float v) {
            return switch (this.type) {
                case ADD -> v + this.value;
                case SUB -> this.turned ? this.value - v : v - this.value;
                case MUL -> v * this.value;
                case DIV -> this.turned ? this.value / v : v / this.value;
                case MIN -> Math.min(v, this.value);
                case MAX -> Math.max(v, this.value);
            };
        }

        @Override
        void bounds(Grid g, long rows, long sign) {
            boolean passes = this.type == BinaryFunction.Type.MUL && this.value > 0 || this.type == BinaryFunction.Type.ADD && this.value == 0;
            this.input.bounds(g, rows, passes ? sign : 0);
            boolean open = this.type == BinaryFunction.Type.DIV && this.turned;
            for (; rows != 0; rows &= rows - 1) {
                int k = Long.numberOfTrailingZeros(rows);
                float a = this.input.low(g, k), b = this.input.high(g, k);
                if (open && !(a > 0 || b < 0)) this.set(g, k, -INFINITY, INFINITY);
                else {
                    a = this.one(a);
                    b = this.one(b);
                    this.set(g, k, Math.min(a, b), Math.max(a, b));
                }
            }
        }

        @Override
        void eval(Grid g, long rows, float[] out) {
            int n = g.size;
            float c = this.value;
            if (this.type == BinaryFunction.Type.MIN || this.type == BinaryFunction.Type.MAX) {   // rows that end up as the constant alone
                long needed = 0;
                boolean min = this.type == BinaryFunction.Type.MIN;
                for (long r = rows; r != 0; r &= r - 1) {
                    int k = Long.numberOfTrailingZeros(r);
                    if (min ? this.input.low(g, k) < c : this.input.high(g, k) > c) needed |= 1L << k;
                }
                if (needed != rows) {
                    if (needed == 0) {
                        Arrays.fill(out, 0, n, c);
                        return;
                    }
                    this.input.eval(g, needed, out);
                    if (min) for (int i = 0; i < n; i++) out[i] = c < out[i] ? c : out[i];
                    else for (int i = 0; i < n; i++) out[i] = c > out[i] ? c : out[i];
                    constantRows(g, rows & ~needed, c, out);
                    return;
                }
            }
            this.input.eval(g, rows, out);
            switch (this.type) {
                case ADD -> {
                    for (int i = 0; i < n; i++) out[i] = out[i] + c;
                }
                case SUB -> {
                    if (this.turned) for (int i = 0; i < n; i++) out[i] = c - out[i];
                    else for (int i = 0; i < n; i++) out[i] = out[i] + -c;
                }
                case MUL -> {
                    for (int i = 0; i < n; i++) out[i] = out[i] * c;
                }
                case DIV -> {
                    if (this.turned) for (int i = 0; i < n; i++) out[i] = c / out[i];
                    else for (int i = 0; i < n; i++) out[i] = out[i] / c;
                }
                case MIN -> {
                    for (int i = 0; i < n; i++) out[i] = c < out[i] ? c : out[i];
                }
                case MAX -> {
                    for (int i = 0; i < n; i++) out[i] = c > out[i] ? c : out[i];
                }
            }
        }
    }

    static void constantRows(Grid g, long rows, float value, float[] out) {
        if (g.kind == Grid.CELL) {
            if (rows != 0) Arrays.fill(out, 0, g.size, value);
            return;
        }
        while (rows != 0) {
            int from = Long.numberOfTrailingZeros(rows), n = Long.numberOfTrailingZeros(~(rows >>> from));
            for (int c = 0, o = from; c < g.columns; c++, o += g.height) Arrays.fill(out, o, o + n, value);
            rows = from + n >= 64 ? 0 : rows & -1L << from + n;
        }
    }

    static final class Clamp extends Node {
        final Node input;
        final float min, max;

        Clamp(Node input, float min, float max) {
            this.input = input;
            this.min = min;
            this.max = max;
            this.cost = input.cost;
            this.always0 = Math.min(max, Math.max(input.always0, min));
            this.always1 = Math.min(max, Math.max(input.always1, min));
        }

        @Override
        void bounds(Grid g, long rows, long sign) {
            this.input.bounds(g, rows, 0);
            for (; rows != 0; rows &= rows - 1) {
                int k = Long.numberOfTrailingZeros(rows);
                this.set(g, k, Math.min(this.max, Math.max(this.input.low(g, k), this.min)), Math.min(this.max, Math.max(this.input.high(g, k), this.min)));
            }
        }

        @Override
        void eval(Grid g, long rows, float[] out) {
            long needed = 0, atMax = 0, atMin = 0;
            for (long r = rows; r != 0; r &= r - 1) {
                int k = Long.numberOfTrailingZeros(r);
                if (this.input.low(g, k) >= this.max) atMax |= 1L << k;
                else if (this.input.high(g, k) <= this.min) atMin |= 1L << k;
                else needed |= 1L << k;
            }
            if (needed != 0) {
                this.input.eval(g, needed, out);
                float min = this.min, max = this.max;
                for (int i = 0, n = g.size; i < n; i++) out[i] = Math.min(max, Math.max(out[i], min));
            }
            constantRows(g, atMax, this.max, out);
            constantRows(g, atMin, this.min, out);
        }
    }

    static final class Binary extends Node {
        final BinaryFunction.Type type;
        /** In the game's order. */
        final Node left, right;

        Binary(BinaryFunction.Type type, Node left, Node right) {
            this.type = type;
            this.left = left;
            this.right = right;
            this.cost = left.cost + right.cost;
            float a = left.always0, b = left.always1, c = right.always0, d = right.always1;
            float low = -INFINITY, high = INFINITY;
            switch (type) {
                case ADD -> {
                    low = a + c;
                    high = b + d;
                }
                case SUB -> {
                    low = a - d;
                    high = b - c;
                }
                case MUL -> {
                    low = Math.min(Math.min(a * c, a * d), Math.min(b * c, b * d));
                    high = Math.max(Math.max(a * c, a * d), Math.max(b * c, b * d));
                }
                case MIN -> {
                    low = Math.min(a, c);
                    high = Math.min(b, d);
                }
                case MAX -> {
                    low = Math.max(a, c);
                    high = Math.max(b, d);
                }
                default -> { }
            }
            if (low <= high) {
                this.always0 = low;
                this.always1 = high;
            }
        }

        @Override
        void bounds(Grid g, long rows, long sign) {
            if (this.type == BinaryFunction.Type.ADD && sign != 0) {   // nothing is added (no building near): the side of zero is the other part's
                Node plain = this.right.cost <= this.left.cost ? this.right : this.left, other = plain == this.right ? this.left : this.right;
                plain.bounds(g, rows, 0);
                long pass = 0;
                for (long r = sign; r != 0; r &= r - 1) {
                    int k = Long.numberOfTrailingZeros(r);
                    if (plain.low(g, k) == 0 && plain.high(g, k) == 0) pass |= 1L << k;
                }
                other.bounds(g, rows, pass);
            } else if (this.type == BinaryFunction.Type.MIN && g.kind != Grid.COARSE) {
                this.left.bounds(g, rows, sign);
                long open = 0;
                for (long r = rows; r != 0; r &= r - 1) {
                    int k = Long.numberOfTrailingZeros(r);
                    float high = this.left.high(g, k);
                    if (high <= this.right.always0) this.set(g, k, this.left.low(g, k), high);
                    else if ((sign >>> k & 1) != 0 && high <= 0) this.set(g, k, -INFINITY, high);
                    else open |= 1L << k;
                }
                if (open == 0) return;
                this.right.bounds(g, open, sign);
                rows = open;
            } else {
                this.left.bounds(g, rows, 0);
                this.right.bounds(g, rows, 0);
            }
            for (; rows != 0; rows &= rows - 1) {
                int k = Long.numberOfTrailingZeros(rows);
                float a = this.left.low(g, k), b = this.left.high(g, k), c = this.right.low(g, k), d = this.right.high(g, k);
                switch (this.type) {
                    case ADD -> this.set(g, k, a + c, b + d);
                    case SUB -> this.set(g, k, a - d, b - c);
                    case MUL -> this.set(g, k, Math.min(Math.min(a * c, a * d), Math.min(b * c, b * d)), Math.max(Math.max(a * c, a * d), Math.max(b * c, b * d)));
                    case DIV -> {
                        if (c > 0 || d < 0) this.set(g, k, Math.min(Math.min(a / c, a / d), Math.min(b / c, b / d)), Math.max(Math.max(a / c, a / d), Math.max(b / c, b / d)));
                        else this.set(g, k, -INFINITY, INFINITY);
                    }
                    case MIN -> this.set(g, k, Math.min(a, c), Math.min(b, d));
                    case MAX -> this.set(g, k, Math.max(a, c), Math.max(b, d));
                }
            }
        }

        @Override
        void eval(Grid g, long rows, float[] out) {
            int n = g.size;
            if (this.type == BinaryFunction.Type.MIN || this.type == BinaryFunction.Type.MAX) {
                this.extreme(g, rows, out, this.type == BinaryFunction.Type.MIN);
                return;
            }
            this.left.eval(g, rows, out);
            float[] b = g.take();
            this.right.eval(g, rows, b);
            switch (this.type) {
                case ADD -> {
                    for (int i = 0; i < n; i++) out[i] = out[i] + b[i];
                }
                case SUB -> {
                    for (int i = 0; i < n; i++) out[i] = out[i] + -b[i];
                }
                case MUL -> {
                    for (int i = 0; i < n; i++) out[i] = out[i] * b[i];
                }
                default -> {
                    for (int i = 0; i < n; i++) out[i] = out[i] / b[i];
                }
            }
            g.back(1);
        }

        /** The lower or higher of two parts: rows where one of them surely wins need only that one. */
        private void extreme(Grid g, long rows, float[] out, boolean min) {
            int n = g.size;
            // first the part that is more likely to make the other one unnecessary
            boolean turn = min ? this.left.always0 > this.right.always0 : this.left.always1 < this.right.always1;
            Node first = turn ? this.right : this.left, second = turn ? this.left : this.right;
            long needLeft = 0, needRight = 0;
            for (long r = rows; r != 0; r &= r - 1) {
                int k = Long.numberOfTrailingZeros(r);
                long bit = 1L << k;
                float a = this.left.low(g, k), b = this.left.high(g, k);
                if (min ? b <= this.right.always0 : a >= this.right.always1) {   // then the bounds of the right part were perhaps never asked for
                    needLeft |= bit;
                    continue;
                }
                float c = this.right.low(g, k), d = this.right.high(g, k);
                if (min ? b <= c : a >= d) needLeft |= bit;
                else if (min ? d <= a : c >= b) needRight |= bit;
                else {
                    needLeft |= bit;
                    needRight |= bit;
                }
            }
            long needFirst = turn ? needRight : needLeft, needSecond = turn ? needLeft : needRight;
            if (needFirst == 0) {
                second.eval(g, rows, out);
                return;
            }
            first.eval(g, needFirst, out);
            if (needSecond == 0) return;
            if (second.cost >= 2 && g.kind == Grid.COARSE) {   // the values that are there now may settle more
                float[] best = g.frame.rowLow;
                largest(g, out, best, !min);
                for (long r = needSecond & needFirst; r != 0; r &= r - 1) {
                    int k = Long.numberOfTrailingZeros(r);
                    if (min ? best[k] <= second.low(g, k) : best[k] >= second.high(g, k)) needSecond &= ~(1L << k);
                }
                if (needSecond == 0) return;
            }
            float[] b = g.take();
            second.eval(g, needSecond, b);
            if (needFirst == rows && needSecond == rows) {
                if (min) for (int i = 0; i < n; i++) out[i] = b[i] < out[i] ? b[i] : out[i];
                else for (int i = 0; i < n; i++) out[i] = b[i] > out[i] ? b[i] : out[i];
            } else {
                long two = needFirst & needSecond;
                copyRows(g, needSecond & ~needFirst, b, out);
                int h = g.height;
                for (long r = two; r != 0; ) {
                    int from = Long.numberOfTrailingZeros(r), m = Long.numberOfTrailingZeros(~(r >>> from));
                    for (int c = 0; c < g.columns; c++) {
                        int o = c * h + from, e = o + m;
                        if (min) for (int i = o; i < e; i++) out[i] = b[i] < out[i] ? b[i] : out[i];
                        else for (int i = o; i < e; i++) out[i] = b[i] > out[i] ? b[i] : out[i];
                    }
                    r = from + m >= 64 ? 0 : r & -1L << from + m;
                }
            }
            g.back(1);
        }
    }

    static final class Lerp extends Node {
        final Node alpha, first, second;

        Lerp(Node alpha, Node first, Node second) {
            this.alpha = alpha;
            this.first = first;
            this.second = second;
            this.cost = alpha.cost + first.cost + second.cost;
            if (alpha.always0 >= 0 && alpha.always1 <= 1) {
                float[] b = between(alpha.always0, alpha.always1, first.always0, first.always1, second.always0, second.always1);
                this.always0 = b[0];
                this.always1 = b[1];
            }
        }

        /** first + alpha * (second - first) with the outcome held between the two, as the exact number is when alpha is from 0 to 1. */
        static float[] between(float a0, float a1, float f0, float f1, float s0, float s1) {
            float d0 = s0 - f1, d1 = s1 - f0;
            float low = f0 + Math.min(Math.min(a0 * d0, a0 * d1), Math.min(a1 * d0, a1 * d1)), high = f1 + Math.max(Math.max(a0 * d0, a0 * d1), Math.max(a1 * d0, a1 * d1));
            if (a0 >= 0 && a1 <= 1) {
                float most = Math.max(Math.max(Math.abs(f0), Math.abs(f1)), Math.max(Math.abs(s0), Math.abs(s1))) * 1.0E-6F;
                low = Math.max(low, Math.min(f0, s0) - most);
                high = Math.min(high, Math.max(f1, s1) + most);
            }
            return low <= high ? new float[] {low, high} : new float[] {-INFINITY, INFINITY};
        }

        @Override
        void bounds(Grid g, long rows, long sign) {
            this.alpha.bounds(g, rows, 0);
            long needFirst = 0, needSecond = 0;
            for (long r = rows; r != 0; r &= r - 1) {
                int k = Long.numberOfTrailingZeros(r);
                float a = this.alpha.low(g, k), b = this.alpha.high(g, k);
                if (!(a == 1 && b == 1)) needFirst |= 1L << k;
                if (!(a == 0 && b == 0)) needSecond |= 1L << k;
            }
            if (needFirst != 0) this.first.bounds(g, needFirst, 0);
            if (needSecond != 0) this.second.bounds(g, needSecond, 0);
            for (; rows != 0; rows &= rows - 1) {
                int k = Long.numberOfTrailingZeros(rows);
                long bit = 1L << k;
                if ((needFirst & bit) == 0) this.set(g, k, this.second.low(g, k), this.second.high(g, k));
                else if ((needSecond & bit) == 0) this.set(g, k, this.first.low(g, k), this.first.high(g, k));
                else {
                    float a = this.alpha.low(g, k), b = this.alpha.high(g, k), f0 = this.first.low(g, k), f1 = this.first.high(g, k), s0 = this.second.low(g, k), s1 = this.second.high(g, k);
                    if (a == b && f0 == f1 && a > 0) this.set(g, k, f0 + a * (s0 - f0), f0 + a * (s1 - f0));
                    else {
                        float[] l = between(a, b, f0, f1, s0, s1);
                        this.set(g, k, l[0], l[1]);
                    }
                }
            }
        }

        @Override
        void eval(Grid g, long rows, float[] out) {
            long needFirst = 0, needSecond = 0;
            for (long r = rows; r != 0; r &= r - 1) {
                int k = Long.numberOfTrailingZeros(r);
                float a = this.alpha.low(g, k), b = this.alpha.high(g, k);
                if (!(a == 1 && b == 1)) needFirst |= 1L << k;
                if (!(a == 0 && b == 0)) needSecond |= 1L << k;
            }
            if (needFirst == 0) {
                this.second.eval(g, rows, out);
                return;
            }
            if (needSecond == 0) {
                this.first.eval(g, rows, out);
                return;
            }
            this.first.eval(g, needFirst, out);
            float[] a = g.take(), s = g.take();
            this.alpha.eval(g, rows, a);
            this.second.eval(g, needSecond, s);
            for (int i = 0, n = g.size; i < n; i++) {
                float v = a[i];
                if (v == 1.0F) out[i] = s[i];
                else if (v != 0.0F) out[i] = out[i] + v * (s[i] - out[i]);
            }
            g.back(2);
        }
    }

    /** One of several functions, chosen by the value of another: function j where the value lies in [edges[j - 1], edges[j]). A choice of a range is the same with the outer two alike. */
    static final class Choice extends Node {
        final Node input;
        final float[] edges;
        final Node[] parts;
        /** Which of the different parts stands at each place. */
        final int[] places;

        Choice(Node input, float[] edges, Node[] parts, int[] places) {
            this.input = input;
            this.edges = edges;
            this.parts = parts;
            this.places = places;
            int cost = input.cost;
            float low = INFINITY, high = -INFINITY;
            for (Node p : parts) {
                cost += p.cost;
                low = Math.min(low, p.always0);
                high = Math.max(high, p.always1);
            }
            this.cost = cost;
            this.always0 = low;
            this.always1 = high;
        }

        private int place(float v) {
            float[] e = this.edges;
            for (int i = 0; i < e.length; i++) if (v < e[i]) return i;
            return e.length;
        }

        /** The parts that can be chosen in a row, as bits. */
        private int possible(Grid g, int k) {
            int bits = 0;
            for (int i = this.place(this.input.low(g, k)), last = this.place(this.input.high(g, k)); i <= last; i++) bits |= 1 << this.places[i];
            return bits;
        }

        @Override
        void bounds(Grid g, long rows, long sign) {
            this.input.bounds(g, rows, 0);
            for (int j = 0; j < this.parts.length; j++) {
                long r = 0;
                for (long q = rows; q != 0; q &= q - 1) {
                    int k = Long.numberOfTrailingZeros(q);
                    if ((this.possible(g, k) >>> j & 1) != 0) r |= 1L << k;
                }
                if (r != 0) this.parts[j].bounds(g, r, 0);
            }
            for (; rows != 0; rows &= rows - 1) {
                int k = Long.numberOfTrailingZeros(rows), bits = this.possible(g, k);
                float low = INFINITY, high = -INFINITY;
                for (int b = bits; b != 0; b &= b - 1) {
                    Node p = this.parts[Integer.numberOfTrailingZeros(b)];
                    low = Math.min(low, p.low(g, k));
                    high = Math.max(high, p.high(g, k));
                }
                this.set(g, k, low, high);
            }
        }

        @Override
        void eval(Grid g, long rows, float[] out) {
            int h = g.height;
            long open = 0;
            int[] row = new int[64];
            for (long r = rows; r != 0; r &= r - 1) {
                int k = Long.numberOfTrailingZeros(r), bits = this.possible(g, k);
                row[k] = bits;
                if ((bits & bits - 1) != 0) open |= 1L << k;
            }
            float[] v = null;
            if (open != 0) {
                v = g.take();
                this.input.eval(g, open, v);
                if (g.kind == Grid.CELL) {
                    int bits = 0;
                    for (int i = 0; i < g.size; i++) bits |= 1 << this.places[this.place(v[i])];
                    row[Long.numberOfTrailingZeros(open)] = bits;
                } else for (long r = open; r != 0; r &= r - 1) {
                    int k = Long.numberOfTrailingZeros(r), bits = 0;
                    for (int c = 0, i = k; c < g.columns; c++, i += h) bits |= 1 << this.places[this.place(v[i])];
                    row[k] = bits;
                }
            }
            long mixed = 0;
            int used = 0;
            for (long r = rows; r != 0; r &= r - 1) {
                int k = Long.numberOfTrailingZeros(r), bits = row[k];
                used |= bits;
                if ((bits & bits - 1) != 0) mixed |= 1L << k;
            }
            if ((used & used - 1) == 0) {
                this.parts[Integer.numberOfTrailingZeros(used)].eval(g, rows, out);
            } else {
                float[] t = g.take();
                for (int j = 0; j < this.parts.length; j++) {
                    long r = 0;
                    for (long q = rows; q != 0; q &= q - 1) {
                        int k = Long.numberOfTrailingZeros(q);
                        if ((row[k] >>> j & 1) != 0) r |= 1L << k;
                    }
                    if (r == 0) continue;
                    this.parts[j].eval(g, r, t);
                    long whole = r & ~mixed;
                    if (whole != 0) copyRows(g, whole, t, out);
                    long some = r & mixed;
                    if (some == 0) continue;
                    if (g.kind == Grid.CELL) {
                        for (int i = 0; i < g.size; i++) if (this.places[this.place(v[i])] == j) out[i] = t[i];
                    } else for (; some != 0; some &= some - 1) {
                        int k = Long.numberOfTrailingZeros(some);
                        for (int c = 0, i = k; c < g.columns; c++, i += h) if (this.places[this.place(v[i])] == j) out[i] = t[i];
                    }
                }
                g.back(1);
            }
            if (v != null) g.back(1);
        }
    }

    private Ops() {}
}
