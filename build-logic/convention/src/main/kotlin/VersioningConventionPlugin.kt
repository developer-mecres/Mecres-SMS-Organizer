import com.mecres.buildlogic.AppVersion
import com.mecres.buildlogic.VersionState
import org.gradle.api.Plugin
import org.gradle.api.Project
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * versionName = UTC build date YYYY.MM.DD, versionCode = YYYYMMDDNN (handoff S8).
 * The same-day counter lives in version.properties at the repo root; CI runs `bumpVersion` before a release build.
 * Exposes `mecresVersionName` and `mecresVersionCode` as extra properties for the app module.
 */
class VersioningConventionPlugin : Plugin<Project> {
    override fun apply(target: Project): Unit = with(target) {
        val file = rootProject.file("version.properties")
        val today = LocalDate.now(ZoneOffset.UTC)
        val state = VersionState.parse(if (file.exists()) file.readText() else "") ?: VersionState(today, 1)
        val name = AppVersion.versionName(state.date)
        val code = AppVersion.versionCode(state.date, state.counter)
        extensions.extraProperties["mecresVersionName"] = name
        extensions.extraProperties["mecresVersionCode"] = code
        tasks.register("bumpVersion") {
            group = "release"
            description = "Moves version.properties to today's date and the next same-day counter."
            doLast {
                val current = VersionState.parse(if (file.exists()) file.readText() else "")
                val next = current?.next(LocalDate.now(ZoneOffset.UTC)) ?: VersionState(LocalDate.now(ZoneOffset.UTC), 1)
                file.writeText(next.toProperties())
                println("Version ${AppVersion.versionName(next.date)} (${AppVersion.versionCode(next.date, next.counter)})")
            }
        }
    }
}
