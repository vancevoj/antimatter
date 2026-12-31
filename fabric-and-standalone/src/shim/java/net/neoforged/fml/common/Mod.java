package net.neoforged.fml.common;

@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.CLASS)
public @interface Mod {
    String value(); net.neoforged.api.distmarker.Dist[] dist() default {};
}
