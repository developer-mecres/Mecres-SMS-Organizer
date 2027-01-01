import com.mecres.buildlogic.AppVersion
import com.mecres.buildlogic.VersionState
import org.gradle.api.Plugin
import org.gradle.api.Project
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * versionName = build date YYYY.MM.DD, versionCode = a build number starting at 10.
 * Both live in version.properties at the repo root; run `bumpVersion` before a release build.
 * Exposes `mecresVersionName`, `mecresVersionCode` and `mecresLegacyVersionCode` (Android 8 and 9 build) as extra
 * properties for the app module.
 */
class VersioningConventionPlugin : Plugin<Project> {
    override fun apply(target: Project): Unit = with(target) {
        val file = rootProject.file("version.properties")
        val today = LocalDate.now(ZoneOffset.UTC)
        val state = VersionState.parse(if (file.exists()) file.readText() else "") ?: VersionState(today, AppVersion.FIRST_CODE)
        val name = AppVersion.versionName(state.date)
        val code = state.code
        extensions.extraProperties["mecresVersionName"] = name
        extensions.extraProperties["mecresVersionCode"] = code
        extensions.extraProperties["mecresLegacyVersionCode"] = AppVersion.legacyCode(code)
        tasks.register("bumpVersion") {
            group = "release"
            description = "Moves version.properties to today's date and the next versionCode."
            doLast {
                val current = VersionState.parse(if (file.exists()) file.readText() else "")
                val next = current?.next(LocalDate.now(ZoneOffset.UTC)) ?: VersionState(LocalDate.now(ZoneOffset.UTC), AppVersion.FIRST_CODE)
                file.writeText(next.toProperties())
                println("Version ${AppVersion.versionName(next.date)} (${next.code})")
            }
        }
    }
}
