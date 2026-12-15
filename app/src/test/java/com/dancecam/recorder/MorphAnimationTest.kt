package com.dancecam.recorder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MorphAnimationTest {

    @Test
    fun bakedTable_has61Frames() {
        assertEquals(61, MorphAnimation.baked.size)
    }

    @Test
    fun bakedTable_boundariesAreZeroAndOne() {
        assertEquals(0f, MorphAnimation.baked[0], 1e-6f)
        assertEquals(1f, MorphAnimation.baked[60], 1e-6f)
    }

    @Test
    fun bakedTable_isMonotonicallyNonDecreasing() {
        for (i in 1 until MorphAnimation.baked.size) {
            assertTrue("frame $i must be >= frame ${i - 1}",
                MorphAnimation.baked[i] >= MorphAnimation.baked[i - 1])
        }
    }

    @Test
    fun frameIndexFor_mapsCorrectly() {
        assertEquals(0, MorphAnimation.frameIndexFor(0f))
        assertEquals(60, MorphAnimation.frameIndexFor(1f))
        val mid = MorphAnimation.frameIndexFor(0.5f)
        assertTrue("mid index $mid should be near 30", mid in 29..31)
    }

    @Test
    fun easeAt_returnsBakedValue() {
        assertEquals(MorphAnimation.baked[30], MorphAnimation.easeAt(0.5f), 1e-6f)
        assertEquals(1f, MorphAnimation.easeAt(1f), 1e-6f)
    }

    @Test
    fun interpolate_atBoundariesReturnsEndpoints() {
        val from = MorphAnimation.capsule
        val to = MorphAnimation.expanded
        assertEquals(from, MorphAnimation.interpolate(from, to, 0f))
        assertEquals(to, MorphAnimation.interpolate(from, to, 1f))
    }

    @Test
    fun interpolate_atMidpointIsBetween() {
        val r = MorphAnimation.interpolate(MorphAnimation.capsule, MorphAnimation.expanded, 0.5f)
        assertTrue(r.width > MorphAnimation.capsule.width && r.width < MorphAnimation.expanded.width)
        assertTrue(r.height > MorphAnimation.capsule.height && r.height < MorphAnimation.expanded.height)
    }

    @Test
    fun runtimeMethods_doNotUseRealTimeTrigonometry() {
        // 单测 cwd 可能是仓库根或 app/ 模块目录，鲁棒定位源文件
        val candidates = listOf(
            File("app/src/main/java/com/dancecam/recorder/ui/MorphAnimation.kt"),
            File("src/main/java/com/dancecam/recorder/ui/MorphAnimation.kt"),
        )
        val source = candidates.firstOrNull { it.exists() }
            ?: error("MorphAnimation.kt not found in: $candidates")
        val src = source.readText()
        val runtime = src.substringAfter("object MorphAnimation")
        // pow 只允许出现在 companion object 的 init 烘焙块内；这里断言 easeAt/interpolate 运行期方法体无 pow/sin/cos
        val easeBody = runtime.substringAfter("fun easeAt").substringBefore("fun lerp")
        assertTrue("easeAt must be pure lookup", !easeBody.contains("pow") && !easeBody.contains("sin") && !easeBody.contains("cos"))
        val lerpBody = runtime.substringAfter("fun lerp").substringBefore("fun frameIndexFor")
        assertTrue("lerp must be pure arithmetic", !lerpBody.contains("pow") && !lerpBody.contains("sin") && !lerpBody.contains("cos"))
    }
}
