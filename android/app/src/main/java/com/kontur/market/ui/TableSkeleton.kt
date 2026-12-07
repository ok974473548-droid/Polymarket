package com.kontur.market

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp

@Composable
internal fun TableSkeleton() {
    // Lab 11 «7в»: a white tile with shimmering rows
    Column(Modifier.fillMaxWidth().height(328.dp).nbTile(RoundedCornerShape(20.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        repeat(5) {
            Row(Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(Modifier.size(40.dp).shimmerWell(androidx.compose.foundation.shape.CircleShape))
                Box(Modifier.weight(1.4f).fillMaxHeight().shimmerWell(RoundedCornerShape(10.dp)))
                Box(Modifier.weight(1f).fillMaxHeight().shimmerWell(RoundedCornerShape(10.dp)))
            }
        }
    }
}


/** Plain sk-block used while a section is waiting for its first API response. */
@Composable
internal fun SiteLoadingBlock(height: Int) {
    Placeholder(height)
}
