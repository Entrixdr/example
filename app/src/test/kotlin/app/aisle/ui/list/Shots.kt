package app.aisle.ui.list

import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import org.robolectric.RuntimeEnvironment

internal const val PHONE = "w411dp-h891dp-420dpi"

/** The narrowest phone that has to work. Together with [LargeText] the hardest screen to fit on. */
internal const val SMALL_PHONE = "w320dp-h640dp-xhdpi"

internal const val ON_ITS_SIDE = "w891dp-h411dp-land-420dpi"

/** What the status bar and the app's own bottom bar take off a screen. */
internal val BetweenBars = Modifier.padding(top = 24.dp, bottom = 80.dp)

/** Runs the test with the letters a person with poor sight would choose. */
@Target(AnnotationTarget.FUNCTION)
annotation class LargeText

/** Has to be the outer rule, because the activity takes the font scale when it starts. */
class LargeTextRule : TestRule {
    override fun apply(base: Statement, description: Description) = object : Statement() {
        override fun evaluate() {
            if (description.getAnnotation(LargeText::class.java) != null) RuntimeEnvironment.setFontScale(1.6f)
            base.evaluate()
        }
    }
}

/** Saves everything on screen, sheets and dialogs included, to build/shots. */
@OptIn(ExperimentalRoborazziApi::class)
internal fun shoot(name: String) =
    captureScreenRoboImage("build/shots/$name.png", RoborazziOptions(taskType = RoborazziTaskType.Record))
