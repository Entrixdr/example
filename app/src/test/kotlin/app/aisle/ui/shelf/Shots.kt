package app.aisle.ui.shelf

import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureScreenRoboImage

/** Draws everything on the screen, sheets included, to app/build/shots for a person to look at. */
@OptIn(ExperimentalRoborazziApi::class)
fun shootScreen(name: String) = captureScreenRoboImage("build/shots/$name.png", RoborazziOptions(taskType = RoborazziTaskType.Record))
