package ee.vance.antimatter.entity;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentContents;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * A component that is only built when someone reads it. Every method delegates to the real component, built once on
 * first use. Used where the platform builds a component every frame "just in case" (entity name tags), so the cost is
 * paid only when the text is actually needed.
 */
public final class LazyComponent implements Component {
    // Retain the original operation and its receiver directly. A captured supplier used to hold both.
    private Object source;
    private Operation<Component> operation;
    private Component real;

    public LazyComponent(Supplier<Component> supplier) {
        this.source = supplier;
    }

    public LazyComponent(Object receiver, Operation<Component> operation) {
        this.source = receiver;
        this.operation = java.util.Objects.requireNonNull(operation);
    }

    public Component real() {
        Component r = this.real;
        if (r == null) {
            r = operation == null ? (Component) ((Supplier<?>) source).get() : operation.call(source);
            this.real = r;
            this.operation = null;
            this.source = null;
        }
        return r;
    }

    public boolean built() {
        return this.real != null;
    }

    @Override
    public Style getStyle() {
        return real().getStyle();
    }

    @Override
    public ComponentContents getContents() {
        return real().getContents();
    }

    @Override
    public String getString() {
        return real().getString();
    }

    @Override
    public String getString(int maxLength) {
        return real().getString(maxLength);
    }

    @Override
    public List<Component> getSiblings() {
        return real().getSiblings();
    }

    @Override
    public String tryCollapseToString() {
        return real().tryCollapseToString();
    }

    @Override
    public MutableComponent plainCopy() {
        return real().plainCopy();
    }

    @Override
    public MutableComponent copy() {
        return real().copy();
    }

    @Override
    public FormattedCharSequence getVisualOrderText() {
        return real().getVisualOrderText();
    }

    @Override
    public <T> Optional<T> visit(FormattedText.StyledContentConsumer<T> acceptor, Style style) {
        return real().visit(acceptor, style);
    }

    @Override
    public <T> Optional<T> visit(FormattedText.ContentConsumer<T> acceptor) {
        return real().visit(acceptor);
    }

    @Override
    public List<Component> toFlatList() {
        return real().toFlatList();
    }

    @Override
    public List<Component> toFlatList(Style style) {
        return real().toFlatList(style);
    }

    @Override
    public boolean contains(Component other) {
        return real().contains(other);
    }

    @Override
    public boolean equals(Object o) {
        return real().equals(o instanceof LazyComponent l ? l.real() : o);
    }

    @Override
    public int hashCode() {
        return real().hashCode();
    }

    @Override
    public String toString() {
        return real().toString();
    }
}
