package com.picxora.app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.picxora.app.R

@Composable
fun VerifiedBadge(
    isVerified: Boolean,
    verifiedTier: String = "",
    size: Dp = 16.dp
) {
    if (!isVerified) return
    val isPro = verifiedTier == "creator_699"
    Image(
        painter = painterResource(
            id = if (isPro) R.drawable.ic_verified_pro else R.drawable.ic_verified_blue
        ),
        contentDescription = if (isPro) "Creator PRO Verified" else "Verified",
        modifier = Modifier.size(size)
    )
}
