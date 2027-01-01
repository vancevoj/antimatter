package ee.vance.antimatter.early;

import static org.lwjgl.opengl.GL32C.*;

/** GL uniform type tables and upload. */
final class Uniforms {
    private Uniforms() {
    }

    static int floatComponents(int type) {
        return switch (type) {
            case GL_FLOAT -> 1;
            case GL_FLOAT_VEC2 -> 2;
            case GL_FLOAT_VEC3 -> 3;
            case GL_FLOAT_VEC4, GL_FLOAT_MAT2 -> 4;
            case GL_FLOAT_MAT3 -> 9;
            case GL_FLOAT_MAT4 -> 16;
            case GL_FLOAT_MAT2x3, GL_FLOAT_MAT3x2 -> 6;
            case GL_FLOAT_MAT2x4, GL_FLOAT_MAT4x2 -> 8;
            case GL_FLOAT_MAT3x4, GL_FLOAT_MAT4x3 -> 12;
            default -> 0;
        };
    }

    static int intComponents(int type) {
        if (isSampler(type)) {
            return 1;
        }
        return switch (type) {
            case GL_INT, GL_BOOL, GL_UNSIGNED_INT -> 1;
            case GL_INT_VEC2, GL_BOOL_VEC2, GL_UNSIGNED_INT_VEC2 -> 2;
            case GL_INT_VEC3, GL_BOOL_VEC3, GL_UNSIGNED_INT_VEC3 -> 3;
            case GL_INT_VEC4, GL_BOOL_VEC4, GL_UNSIGNED_INT_VEC4 -> 4;
            default -> 0;
        };
    }

    static boolean isSampler(int type) {
        return switch (type) {
            case GL_SAMPLER_1D, GL_SAMPLER_2D, GL_SAMPLER_3D, GL_SAMPLER_CUBE, GL_SAMPLER_1D_SHADOW, GL_SAMPLER_2D_SHADOW,
                 GL_SAMPLER_2D_ARRAY, GL_SAMPLER_BUFFER, GL_SAMPLER_2D_RECT, GL_INT_SAMPLER_2D, GL_UNSIGNED_INT_SAMPLER_2D,
                 GL_SAMPLER_2D_MULTISAMPLE -> true;
            default -> false;
        };
    }

    static boolean colorFormat(int internalFormat) {
        return switch (internalFormat) {
            case GL_RGBA8, GL_RGBA, GL_RGB8, GL_RGB, GL_R8, GL_RED, GL_RG8, GL_RG -> true;
            default -> false;
        };
    }

    static boolean depthFormat(int internalFormat) {
        return switch (internalFormat) {
            case GL_DEPTH_COMPONENT, GL_DEPTH_COMPONENT16, GL_DEPTH_COMPONENT24, GL_DEPTH_COMPONENT32, GL_DEPTH_COMPONENT32F -> true;
            default -> false;
        };
    }

    static void upload(int loc, int type, float[] f, int[] i) {
        if (loc < 0) {
            return;
        }
        if (f != null) {
            switch (type) {
                case GL_FLOAT -> glUniform1fv(loc, f);
                case GL_FLOAT_VEC2 -> glUniform2fv(loc, f);
                case GL_FLOAT_VEC3 -> glUniform3fv(loc, f);
                case GL_FLOAT_VEC4 -> glUniform4fv(loc, f);
                case GL_FLOAT_MAT2 -> glUniformMatrix2fv(loc, false, f);
                case GL_FLOAT_MAT3 -> glUniformMatrix3fv(loc, false, f);
                case GL_FLOAT_MAT4 -> glUniformMatrix4fv(loc, false, f);
                case GL_FLOAT_MAT2x3 -> glUniformMatrix2x3fv(loc, false, f);
                case GL_FLOAT_MAT3x2 -> glUniformMatrix3x2fv(loc, false, f);
                case GL_FLOAT_MAT2x4 -> glUniformMatrix2x4fv(loc, false, f);
                case GL_FLOAT_MAT4x2 -> glUniformMatrix4x2fv(loc, false, f);
                case GL_FLOAT_MAT3x4 -> glUniformMatrix3x4fv(loc, false, f);
                case GL_FLOAT_MAT4x3 -> glUniformMatrix4x3fv(loc, false, f);
                default -> {
                }
            }
            return;
        }
        switch (type) {
            case GL_UNSIGNED_INT -> glUniform1uiv(loc, i);
            case GL_UNSIGNED_INT_VEC2 -> glUniform2uiv(loc, i);
            case GL_UNSIGNED_INT_VEC3 -> glUniform3uiv(loc, i);
            case GL_UNSIGNED_INT_VEC4 -> glUniform4uiv(loc, i);
            case GL_INT_VEC2, GL_BOOL_VEC2 -> glUniform2iv(loc, i);
            case GL_INT_VEC3, GL_BOOL_VEC3 -> glUniform3iv(loc, i);
            case GL_INT_VEC4, GL_BOOL_VEC4 -> glUniform4iv(loc, i);
            default -> glUniform1iv(loc, i);
        }
    }
}
