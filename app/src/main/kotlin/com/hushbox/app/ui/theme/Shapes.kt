package com.hushbox.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/** Общий радиус скругления кнопок и выбранного пункта бокового меню. */
private val HushboxCornerRadius = 12.dp

/**
 * Единая форма кнопок с видимым контейнером (`Button`, `OutlinedButton`) — прямоугольник со
 * скруглёнными углами вместо стандартной «пилюли». Передаётся явно через параметр `shape`:
 * в Material3 1.4 `ButtonDefaults.shape` берётся из токена `CornerFull`, а не из
 * `MaterialTheme.shapes`, поэтому переопределение `Shapes` в теме на кнопки не влияет.
 */
val HushboxButtonShape = RoundedCornerShape(HushboxCornerRadius)

/** Форма подсветки выбранного пункта бокового меню (`NavigationDrawerItem`) — по той же
 * причине, что и [HushboxButtonShape], передаётся явно. */
val HushboxDrawerItemShape = RoundedCornerShape(HushboxCornerRadius)
