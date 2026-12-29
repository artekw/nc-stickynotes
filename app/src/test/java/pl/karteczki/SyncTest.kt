package pl.karteczki

import android.app.Application
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class)
class SyncTest(real: Boolean) : SyncScenarios(real) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "nextcloud={0}")
        fun servers() = listOf(arrayOf(false), arrayOf(true))
    }

    override fun context(): Context = RuntimeEnvironment.getApplication()
    override fun idle() = ShadowLooper.idleMainLooper()
}
