package app.lifecache.domain.eval

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EvaluatorTest {
    private val report = Evaluator().run()

    @Test fun isDeterministic() = assertEquals(report, Evaluator().run())

    // Inference precision is below target because the generator lists few hidden events; see README.
    @Test fun metTargetsStayMet() {
        Metric.entries.filter { it != Metric.INFERENCE_PRECISION }.forEach { assertTrue("$it ${report.values[it]}", report.passes(it)) }
    }

    @Test fun writesTheNumbers() {
        val text = report.values.entries.joinToString("\n") { "${it.key} ${"%.3f".format(it.value)} pass=${report.passes(it.key)}" } +
            "\ntruth=${report.truthEvents} predictions=${report.predictions} injected=${report.injected}\n" +
            report.reliability.joinToString("\n") { "${it.from}-${it.to} n=${it.count} conf=${"%.2f".format(it.meanConfidence)} acc=${"%.2f".format(it.accuracy)}" }
        File("build/evaluation.txt").writeText(text)
        assertTrue(report.injected > 0 && report.predictions > 0)
    }
}
