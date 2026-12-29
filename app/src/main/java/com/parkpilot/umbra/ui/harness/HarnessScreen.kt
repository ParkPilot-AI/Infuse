package com.parkpilot.umbra.ui.harness

import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.util.DebugTextViewHelper
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.tv.material3.darkColorScheme

private val Background = Color(0xFF0B0C10)
private val Accent = Color(0xFFF2B45A)

/**
 * Plain test screen for phase 1: connect, pick a file, play it. Phase 2 replaces this whole package.
 */
@Composable
fun HarnessScreen(viewModel: HarnessViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    MaterialTheme(colorScheme = darkColorScheme(background = Background, onBackground = Color.White)) {
        Box(Modifier.fillMaxSize().background(Background)) {
            BackHandler(enabled = state.screen != HarnessState.Screen.Form, onBack = viewModel::back)
            when (val screen = state.screen) {
                HarnessState.Screen.Form -> ConnectForm(state, viewModel::connect)
                is HarnessState.Screen.Folder -> Folder(screen, state, viewModel::open)
                is HarnessState.Screen.Playing -> Video(viewModel.player)
            }
        }
    }
}

@Composable
private fun ConnectForm(state: HarnessState, onConnect: (String, String, String, String) -> Unit) {
    var host by rememberSaveable { mutableStateOf("") }
    var share by rememberSaveable { mutableStateOf("") }
    var user by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") } // not saved to the instance state bundle
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocus() }

    Column(
        Modifier.padding(horizontal = 58.dp, vertical = 28.dp).width(460.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Connect to a share", color = Color.White, style = MaterialTheme.typography.headlineSmall)
        Field("Server (IP or hostname)", host, { host = it }, "host", Modifier.focusRequester(first), KeyboardType.Uri)
        Field("Share name", share, { share = it }, "share")
        Field("Username (empty for guest)", user, { user = it }, "user")
        Field("Password", password, { password = it }, "password", type = KeyboardType.Password)
        Button(onClick = { onConnect(host, share, user, password) }, modifier = Modifier.testTag("connect")) {
            Text(if (state.busy) "Connecting…" else "Connect")
        }
        ErrorText(state.error)
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
    type: KeyboardType = KeyboardType.Text,
) {
    var focused by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = Color.White.copy(alpha = 0.6f), style = MaterialTheme.typography.labelMedium)
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White),
            cursorBrush = SolidColor(Accent),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = type, imeAction = ImeAction.Next),
            visualTransformation =
                if (type == KeyboardType.Password) PasswordVisualTransformation() else VisualTransformation.None,
            modifier = modifier
                .testTag(tag)
                .onFocusChanged { focused = it.isFocused }
                .fillMaxWidth()
                .border(2.dp, if (focused) Accent else Color.White.copy(alpha = 0.2f), RoundedCornerShape(8.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun Folder(
    screen: HarnessState.Screen.Folder,
    state: HarnessState,
    onOpen: (com.parkpilot.umbra.domain.model.MediaEntry) -> Unit,
) {
    val first = remember(screen.path) { FocusRequester() }
    LaunchedEffect(screen.path) { if (screen.entries.isNotEmpty()) first.requestFocus() }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 58.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Text("/" + screen.path, color = Color.White, style = MaterialTheme.typography.headlineSmall)
            ErrorText(state.error)
            if (screen.entries.isEmpty()) Text("No folders or videos here", color = Color.White.copy(alpha = 0.6f))
        }
        itemsIndexed(screen.entries, key = { _, entry -> entry.path }) { index, entry ->
            ListItem(
                selected = false,
                onClick = { onOpen(entry) },
                headlineContent = { Text(entry.name) },
                trailingContent = {
                    Text(if (entry.isFolder) "Folder" else "%.1f GB".format(entry.sizeBytes / 1e9))
                },
                modifier = Modifier
                    .testTag("entry:${entry.name}")
                    .then(if (index == 0) Modifier.focusRequester(first) else Modifier),
            )
        }
    }
}

@Composable
private fun ErrorText(error: String?) {
    if (error != null) Text(error, color = Color(0xFFFF8A80), modifier = Modifier.testTag("error"))
}

/** Media3's stock controls, plus a line with codec, resolution and dropped frames for checking. */
@Composable
private fun Video(player: ExoPlayer) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            FrameLayout(context).apply {
                val video = PlayerView(context).apply {
                    keepScreenOn = true
                    isFocusable = true
                    this.player = player
                }
                val info = TextView(context).apply {
                    setTextColor(android.graphics.Color.WHITE)
                    setBackgroundColor(0x99000000.toInt())
                    setPadding(24, 16, 24, 16)
                }
                addView(video)
                addView(info, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END))
                tag = video to DebugTextViewHelper(player, info).apply { start() }
                video.post { video.requestFocus() }
            }
        },
        onRelease = { root ->
            @Suppress("UNCHECKED_CAST")
            val (video, debug) = root.tag as Pair<PlayerView, DebugTextViewHelper>
            debug.stop()
            video.player = null
        },
    )
}
