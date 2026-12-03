package app.lifecache.domain

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Rule 4: domain/ is pure Kotlin. Fails if any domain file imports android.* or androidx.*. */
class DomainPurityTest {
    @Test fun noAndroidImports() {
        val root = File("src/main/java/app/lifecache/domain")
        assertTrue("domain sources not found from ${File(".").absolutePath}", root.isDirectory)
        val offenders = root.walkTopDown().filter { it.extension == "kt" }.filter { f ->
            f.readLines().any { it.startsWith("import android.") || it.startsWith("import androidx.") }
        }.map { it.name }.toList()
        assertTrue("Android imports in domain: $offenders", offenders.isEmpty())
    }
}
