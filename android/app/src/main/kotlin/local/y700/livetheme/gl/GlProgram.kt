package local.y700.livetheme.gl

import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Fullscreen single-triangle VBO + VAO for OpenGL ES 3.0 post-processing and procedural scenes.
 * Vertices cover NDC [-1, 1] without diagonal seam artifacts.
 */
class FullscreenTriangle {
    private var vaoId: Int = 0
    private var vboId: Int = 0

    init {
        val vaos = IntArray(1)
        val vbos = IntArray(1)
        GLES30.glGenVertexArrays(1, vaos, 0)
        GLES30.glGenBuffers(1, vbos, 0)
        vaoId = vaos[0]
        vboId = vbos[0]

        val vertices = floatArrayOf(
            -1.0f, -1.0f,
            3.0f, -1.0f,
            -1.0f, 3.0f,
        )
        val buffer = ByteBuffer
            .allocateDirect(vertices.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        buffer.put(vertices).position(0)

        GLES30.glBindVertexArray(vaoId)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
        GLES30.glBufferData(
            GLES30.GL_ARRAY_BUFFER,
            vertices.size * 4,
            buffer,
            GLES30.GL_STATIC_DRAW,
        )
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindVertexArray(0)
    }

    fun draw() {
        if (vaoId == 0) return
        GLES30.glBindVertexArray(vaoId)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        GLES30.glBindVertexArray(0)
    }

    fun release() {
        if (vboId != 0) {
            GLES30.glDeleteBuffers(1, intArrayOf(vboId), 0)
            vboId = 0
        }
        if (vaoId != 0) {
            GLES30.glDeleteVertexArrays(1, intArrayOf(vaoId), 0)
            vaoId = 0
        }
    }
}

/**
 * OpenGL ES 3.0 shader program wrapper with uniform location cache and Adreno `[0]` array fallback.
 */
class GlProgram private constructor(
    val programId: Int,
    val tag: String,
) {
    private val uniformLocations = HashMap<String, Int>(24)
    private var released = false

    fun use() {
        if (!released && programId != 0) {
            GLES30.glUseProgram(programId)
        }
    }

    fun getUniformLocation(name: String): Int {
        if (released || programId == 0) return -1
        val cached = uniformLocations[name]
        if (cached != null) return cached

        var loc = GLES30.glGetUniformLocation(programId, name)
        if (loc < 0 && !name.contains('[')) {
            loc = GLES30.glGetUniformLocation(programId, "$name[0]")
        }
        uniformLocations[name] = loc
        return loc
    }

    fun set1f(name: String, v: Float) {
        val loc = getUniformLocation(name)
        if (loc >= 0) GLES30.glUniform1f(loc, v)
    }

    fun set1i(name: String, v: Int) {
        val loc = getUniformLocation(name)
        if (loc >= 0) GLES30.glUniform1i(loc, v)
    }

    fun set2f(name: String, x: Float, y: Float) {
        val loc = getUniformLocation(name)
        if (loc >= 0) GLES30.glUniform2f(loc, x, y)
    }

    fun set3f(name: String, x: Float, y: Float, z: Float) {
        val loc = getUniformLocation(name)
        if (loc >= 0) GLES30.glUniform3f(loc, x, y, z)
    }

    fun set3fv(name: String, values: FloatArray, count: Int = values.size / 3) {
        val loc = getUniformLocation(name)
        if (loc >= 0 && count > 0 && values.size >= count * 3) {
            GLES30.glUniform3fv(loc, count, values, 0)
        }
    }

    fun set4f(name: String, x: Float, y: Float, z: Float, w: Float) {
        val loc = getUniformLocation(name)
        if (loc >= 0) GLES30.glUniform4f(loc, x, y, z, w)
    }

    fun set4fv(name: String, values: FloatArray, count: Int = values.size / 4) {
        val loc = getUniformLocation(name)
        if (loc >= 0 && count > 0 && values.size >= count * 4) {
            GLES30.glUniform4fv(loc, count, values, 0)
        }
    }

    fun release() {
        if (!released && programId != 0) {
            GLES30.glDeleteProgram(programId)
            uniformLocations.clear()
            released = true
        }
    }

    companion object {
        val FULLSCREEN_VERTEX_SHADER: String = """
            #version 300 es
            precision highp float;
            layout(location = 0) in vec2 aPos;
            out vec2 vUv;
            void main() {
                vUv = aPos * 0.5 + 0.5;
                gl_Position = vec4(aPos, 0.0, 1.0);
            }
        """.trimIndent()

        val BLIT_FRAGMENT_SHADER: String = """
            #version 300 es
            precision highp float;
            in vec2 vUv;
            out vec4 fragColor;
            uniform sampler2D uTex;
            void main() {
                fragColor = texture(uTex, vUv);
            }
        """.trimIndent()

        fun compile(
            tag: String,
            fragmentSource: String,
            vertexSource: String = FULLSCREEN_VERTEX_SHADER,
        ): GlProgram {
            val vs = compileShader(GLES30.GL_VERTEX_SHADER, vertexSource, "$tag:VS")
            val fs = try {
                compileShader(GLES30.GL_FRAGMENT_SHADER, fragmentSource, "$tag:FS")
            } catch (t: Throwable) {
                GLES30.glDeleteShader(vs)
                throw t
            }

            val prog = GLES30.glCreateProgram()
            if (prog == 0) {
                GLES30.glDeleteShader(vs)
                GLES30.glDeleteShader(fs)
                throw IllegalStateException("glCreateProgram returned 0 for $tag")
            }

            GLES30.glAttachShader(prog, vs)
            GLES30.glAttachShader(prog, fs)
            GLES30.glLinkProgram(prog)
            GLES30.glDeleteShader(vs)
            GLES30.glDeleteShader(fs)

            val linkStatus = IntArray(1)
            GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, linkStatus, 0)
            if (linkStatus[0] != GLES30.GL_TRUE) {
                val infoLog = GLES30.glGetProgramInfoLog(prog)
                GLES30.glDeleteProgram(prog)
                throw IllegalStateException("Program link failed ($tag): $infoLog")
            }

            return GlProgram(prog, tag)
        }

        private fun compileShader(type: Int, source: String, tag: String): Int {
            val shader = GLES30.glCreateShader(type)
            if (shader == 0) {
                throw IllegalStateException("glCreateShader returned 0 for $tag")
            }
            GLES30.glShaderSource(shader, source)
            GLES30.glCompileShader(shader)

            val compileStatus = IntArray(1)
            GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, compileStatus, 0)
            if (compileStatus[0] != GLES30.GL_TRUE) {
                val infoLog = GLES30.glGetShaderInfoLog(shader)
                GLES30.glDeleteShader(shader)
                throw IllegalStateException("Shader compile failed ($tag): $infoLog")
            }
            return shader
        }
    }
}
