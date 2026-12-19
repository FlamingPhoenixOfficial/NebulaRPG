package self.twilight.game;

import org.joml.Matrix4f;
import org.lwjgl.system.MemoryStack;

import java.nio.FloatBuffer;

import static org.lwjgl.opengl.GL20.*;

public class ShaderProgram {
    private final int program;
    private final int mvpLoc;
    private final int texLoc;
    private final int brightnessLoc;

    public ShaderProgram() {
        int vs = compile(GL_VERTEX_SHADER, """
                #version 330 core
                layout(location = 0) in vec3 aPos;
                layout(location = 1) in vec2 aUV;
                layout(location = 2) in float aShade;
                uniform mat4 uMVP;
                out vec2 vUV;
                out float vShade;
                void main() {
                    gl_Position = uMVP * vec4(aPos, 1.0);
                    vUV = aUV;
                    vShade = aShade;
                }
                """);
        int fs = compile(GL_FRAGMENT_SHADER, """
                #version 330 core
                in vec2 vUV;
                in float vShade;
                uniform sampler2D uTex;
                uniform float uBrightness;
                out vec4 FragColor;
                void main() {
                    vec4 c = texture(uTex, vUV);
                    FragColor = vec4(clamp(c.rgb * vShade * uBrightness, 0.0, 1.0), 1.0);
                }
                """);

        program = glCreateProgram();
        glAttachShader(program, vs);
        glAttachShader(program, fs);
        glLinkProgram(program);
        if (glGetProgrami(program, GL_LINK_STATUS) == 0) {
            throw new IllegalStateException("Shader link failed: " + glGetProgramInfoLog(program));
        }
        glDeleteShader(vs);
        glDeleteShader(fs);
        mvpLoc = glGetUniformLocation(program, "uMVP");
        texLoc = glGetUniformLocation(program, "uTex");
        brightnessLoc = glGetUniformLocation(program, "uBrightness");
    }

    private static int compile(int type, String source) {
        int shader = glCreateShader(type);
        glShaderSource(shader, source);
        glCompileShader(shader);
        if (glGetShaderi(shader, GL_COMPILE_STATUS) == 0) {
            throw new IllegalStateException("Shader compile failed: " + glGetShaderInfoLog(shader));
        }
        return shader;
    }

    public void bind() {
        glUseProgram(program);
    }

    public void setMVP(Matrix4f mvp) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            FloatBuffer buf = stack.mallocFloat(16);
            mvp.get(buf);
            glUniformMatrix4fv(mvpLoc, false, buf);
        }
    }

    public void setTexture(int unit) {
        glUniform1i(texLoc, unit);
    }

    public void setBrightness(float brightness) {
        glUniform1f(brightnessLoc, brightness);
    }
}
