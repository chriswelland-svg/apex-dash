package com.apexdash.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.apexdash.ui.components.Tile

@Composable internal fun HeldGWidget(ctx: WidgetContext, modifier: Modifier) = Tile(modifier, label = "HELD_G") { }
@Composable internal fun CornerShapeWidget(ctx: WidgetContext, modifier: Modifier) = Tile(modifier, label = "CORNER_SHAPE") { }
@Composable internal fun WaterCupWidget(ctx: WidgetContext, modifier: Modifier) = Tile(modifier, label = "WATER_CUP") { }
@Composable internal fun CoDriverWidget(ctx: WidgetContext, modifier: Modifier) = Tile(modifier, label = "CO_DRIVER") { }
@Composable internal fun TiltWidget(ctx: WidgetContext, modifier: Modifier) = Tile(modifier, label = "TILT") { }
@Composable internal fun GearLadderWidget(ctx: WidgetContext, modifier: Modifier) = Tile(modifier, label = "GEAR_LADDER") { }
@Composable internal fun TurboTimerWidget(ctx: WidgetContext, modifier: Modifier) = Tile(modifier, label = "TURBO_TIMER") { }
@Composable internal fun TimeslipWidget(ctx: WidgetContext, modifier: Modifier) = Tile(modifier, label = "TIMESLIP") { }
@Composable internal fun SpeedAlarmWidget(ctx: WidgetContext, modifier: Modifier) = Tile(modifier, label = "SPEED_ALARM") { }
@Composable internal fun BreakTimeWidget(ctx: WidgetContext, modifier: Modifier) = Tile(modifier, label = "BREAK_TIME") { }
