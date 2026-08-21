package com.nimbuskey.ime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nimbuskey.ime.keyboard.CursorDirection
import com.nimbuskey.ime.keyboard.KeyboardAction

@Composable
internal fun EditingPanel(
    onAction: (KeyboardAction) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(280.dp)
            .background(Color(0xFF1B1C1E))
    ) {
        // Toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { onAction(KeyboardAction.ToggleEditingPanel) }) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardReturn,
                    contentDescription = "Back to keyboard",
                    tint = Color.White
                )
            }
            Text(
                text = "Text Editing",
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 8.dp)
            )
        }

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Text Actions
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1.2f)
            ) {
                EditingButton("Select All", Icons.Default.SelectAll) { onAction(KeyboardAction.SelectAll) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EditingButton("Cut", Icons.Default.ContentCut, modifier = Modifier.weight(1f)) { onAction(KeyboardAction.Cut) }
                    EditingButton("Copy", Icons.Default.ContentCopy, modifier = Modifier.weight(1f)) { onAction(KeyboardAction.Copy) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EditingButton("Paste", Icons.Default.ContentPaste, modifier = Modifier.weight(1f)) { onAction(KeyboardAction.Paste) }
                    EditingButton("Undo", Icons.AutoMirrored.Filled.Undo, modifier = Modifier.weight(1f)) { onAction(KeyboardAction.Undo) }
                }
            }

            Spacer(modifier = Modifier.width(16.dp))

            // Cursor Control
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                IconButton(
                    onClick = { onAction(KeyboardAction.MoveCursor(CursorDirection.UP)) },
                    modifier = Modifier.background(Color(0xFF424345), RoundedCornerShape(8.dp))
                ) {
                    Icon(Icons.Default.KeyboardArrowUp, "Up", tint = Color.White)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    IconButton(
                        onClick = { onAction(KeyboardAction.MoveCursor(CursorDirection.LEFT)) },
                        modifier = Modifier.background(Color(0xFF424345), RoundedCornerShape(8.dp))
                    ) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Left", tint = Color.White)
                    }
                    IconButton(
                        onClick = { onAction(KeyboardAction.MoveCursor(CursorDirection.DOWN)) },
                        modifier = Modifier.background(Color(0xFF424345), RoundedCornerShape(8.dp))
                    ) {
                        Icon(Icons.Default.KeyboardArrowDown, "Down", tint = Color.White)
                    }
                    IconButton(
                        onClick = { onAction(KeyboardAction.MoveCursor(CursorDirection.RIGHT)) },
                        modifier = Modifier.background(Color(0xFF424345), RoundedCornerShape(8.dp))
                    ) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Right", tint = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun EditingButton(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        modifier = modifier.height(48.dp).fillMaxWidth(),
        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF424345)),
        shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(horizontal = 8.dp)
    ) {
        Icon(icon, null, modifier = Modifier.size(18.dp), tint = Color.White)
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = 11.sp, color = Color.White, maxLines = 1)
    }
}
