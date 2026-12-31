package ee.vance.antimatter.rendercore;

/** Duck interface on vanilla's {@code Uniform} (render core mixin). */
public interface CoreUniform {
    /** Which uniforms may skip unchanged uploads (vetted by the shader), and forgets the remembered value. */
    void antimatter$allowSkip(boolean ok);

    /** Forgets the remembered value: the next upload is sent. */
    void antimatter$forget();
}
