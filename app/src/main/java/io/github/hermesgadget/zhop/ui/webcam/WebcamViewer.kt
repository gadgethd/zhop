package io.github.hermesgadget.zhop.ui.webcam

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.core.model.WebcamConfig
import io.github.hermesgadget.zhop.ui.components.CameraTemperatureBadge
import io.github.hermesgadget.zhop.ui.components.LiveCamera

@Composable
fun WebcamViewer(
    webcams: List<WebcamConfig>,
    initialPage: Int = 0,
    temperatureOverlay: String? = null,
    onDismiss: () -> Unit,
) {
    val pagerState = rememberPagerState(initialPage = initialPage.coerceIn(0, (webcams.size - 1).coerceAtLeast(0))) {
        webcams.size.coerceAtLeast(1)
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (webcams.isEmpty()) {
            Text(stringResource(R.string.webcam_none), color = Color.White, modifier = Modifier.align(Alignment.Center))
        } else {
            HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                val camera = webcams[page]
                Box(Modifier.fillMaxSize()) {
                    LiveCamera(
                        streamUrl = camera.streamUrl,
                        snapshotUrl = camera.snapshotUrl,
                        modifier = Modifier.fillMaxSize(),
                        rotationDegrees = camera.rotation,
                        flipHorizontal = camera.flipH,
                        flipVertical = camera.flipV,
                        contentDescription = stringResource(R.string.webcam_camera_description, camera.name),
                    )
                    Column(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (temperatureOverlay != null) CameraTemperatureBadge(temperatureOverlay)
                        Surface(
                            color = Color.Black.copy(alpha = 0.55f),
                            contentColor = Color.White,
                            shape = RoundedCornerShape(50),
                        ) {
                            Text(
                                camera.name,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                        if (webcams.size > 1) {
                            Text(
                                stringResource(R.string.webcam_page_indicator, page + 1, webcams.size),
                                color = Color.White.copy(alpha = 0.8f),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
            }
        }
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.align(Alignment.TopEnd).padding(16.dp)
                .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(50)),
        ) {
            Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.webcam_close), tint = Color.White)
        }
    }
}
