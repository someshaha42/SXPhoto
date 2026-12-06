package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.ImageCropRect
import com.example.model.ImageCropShape
import com.example.ui.PendingImportPhoto
import com.example.ui.theme.MinimalistRoyalBlue
import com.example.ui.theme.StudioStyleTheme
import com.example.ui.theme.glassSurface
import com.example.ui.theme.studioOutlinedButtonColors

@Composable
fun PendingPhotoCropOverlay(
    pendingPhoto: PendingImportPhoto,
    onDelete: () -> Unit,
    onDone: (crop: ImageCropRect, shape: ImageCropShape) -> Unit
) {
    BackHandler(onBack = onDelete)

    val cropState = rememberUniversalCropState(
        key = pendingPhoto.id,
        initialFrame = ImageCropRect(),
        minScale = 0.25f,
        maxScale = 12f,
        minCropSpan = 0.04f,
        clampToUnitBounds = true
    )

    Surface(
        color = Color.Transparent,
        contentColor = Color.White,
        modifier = Modifier
            .fillMaxSize()
            .testTag("pending_photo_crop_overlay")
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            CropWorkspaceBackdrop(modifier = Modifier.fillMaxSize())

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                // Top bar: Delete (left) and Done (right)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .glassSurface(shape = RoundedCornerShape(999.dp), elevated = true)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onDelete,
                        shape = RoundedCornerShape(999.dp),
                        colors = studioOutlinedButtonColors(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier.testTag("import_crop_delete_button")
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Delete", fontWeight = FontWeight.Bold)
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "Crop Photo",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = StudioStyleTheme.colors.ink
                        )
                    }

                    Button(
                        onClick = { onDone(cropState.computeFinalCropRect(), ImageCropShape.RECTANGLE) },
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MinimalistRoyalBlue, contentColor = Color.White),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        modifier = Modifier.testTag("import_crop_done_button")
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = "Done", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Done", fontWeight = FontWeight.Bold)
                    }
                }

                UniversalCropViewport(
                    state = cropState,
                    bitmap = pendingPhoto.previewBitmap,
                    contentDescription = pendingPhoto.displayName,
                    tagPrefix = "import_crop",
                    sceneImageTag = "import_crop_scene_image",
                    gestureKey = pendingPhoto.id,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            }
        }
    }
}
