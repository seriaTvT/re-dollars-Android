package mk.ry.redollars

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import dagger.hilt.android.AndroidEntryPoint
import android.webkit.WebView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.hilt.navigation.compose.hiltViewModel
import javax.inject.Inject
import mk.ry.redollars.bmo.BmoRenderer
import mk.ry.redollars.bmo.LocalBmoRenderer
import mk.ry.redollars.data.MessageRepository
import mk.ry.redollars.push.RedollarsMessagingService
import mk.ry.redollars.ui.chat.ChatScreen
import mk.ry.redollars.ui.chat.Lightbox
import mk.ry.redollars.ui.render.AudioPlayer
import mk.ry.redollars.ui.render.LocalAudioPlayer
import mk.ry.redollars.ui.render.LocalImageViewer
import mk.ry.redollars.ui.render.ImageSet
import mk.ry.redollars.ui.render.ImageViewer
import mk.ry.redollars.ui.theme.RedollarsTheme

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var bmoRenderer: BmoRenderer
    @Inject lateinit var audioPlayer: AudioPlayer
    @Inject lateinit var repo: MessageRepository

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        // Must run before super.onCreate(): shows the branded splash during cold start,
        // then swaps to postSplashScreenTheme (Theme.Redollars) at the first frame.
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        consumeJumpIntent(intent)
        setContent {
            RedollarsApp(bmoRenderer, audioPlayer) {
                if (Build.VERSION.SDK_INT >= 33 &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        consumeJumpIntent(intent)
    }

    private fun consumeJumpIntent(intent: Intent?) {
        if (intent?.action == mk.ry.redollars.listen.ListenService.OPEN_ROOM) {
            repo.openListen.value = true
            intent.action = null
        }
        val id = intent?.getLongExtra(RedollarsMessagingService.EXTRA_JUMP_MESSAGE_ID, 0L) ?: 0L
        if (id > 0) {
            repo.pushJumpRequests.value = id
            intent?.removeExtra(RedollarsMessagingService.EXTRA_JUMP_MESSAGE_ID)
        }
    }
}

@Composable
private fun RedollarsApp(
    bmoRenderer: BmoRenderer,
    audioPlayer: AudioPlayer,
    requestNotifications: () -> Unit,
) {
    val vm: ChatViewModel = hiltViewModel()
    RedollarsTheme(dynamicColor = vm.dynamicColor, mode = vm.themeMode, chatSize = vm.chatSize) {
        Surface(modifier = Modifier.fillMaxSize()) {
            LaunchedEffect(Unit) { vm.start() }
            LaunchedEffect(vm.authReady) {
                if (vm.authReady && vm.shouldAskNotifications()) requestNotifications()
            }

            var webView by remember(vm.pageId) { mutableStateOf<WebView?>(null) }
            var lightbox by remember { mutableStateOf<ImageSet?>(null) }
            val viewer = remember { ImageViewer { lightbox = it } }

            var firstFrame by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                withFrameNanos { }
                firstFrame = true
            }
            androidx.activity.compose.BackHandler(vm.showLogin) { vm.dismissLogin() }

            LifecycleStartEffect(Unit) {
                vm.setForeground(true)
                onStopOrDispose { vm.setForeground(false) }
            }

            CompositionLocalProvider(
                LocalImageViewer provides viewer,
                LocalBmoRenderer provides bmoRenderer,
                LocalAudioPlayer provides audioPlayer,
            ) {
                Box(Modifier.fillMaxSize()) {
                    if (!vm.showLogin) {
                        ChatScreen(
                            vm = vm,
                            onSend = { text ->
                                val info = vm.session
                                val wv = webView
                                when {
                                    vm.editing != null -> vm.submitEdit(text)
                                    info == null -> vm.noteSend("请先登录")
                                    wv == null -> vm.noteSend("正在准备聊天，请稍后重试")
                                    else -> {
                                        vm.beginSend(text)?.let { post ->
                                            wv.evaluateJavascript(buildPostJs(post), null)
                                        }
                                    }
                                }
                            },
                            onOpenLogin = vm::openLogin,
                        )
                    }

                    val url = vm.pageUrl
                    val id = vm.pageId
                    if (firstFrame && url != null) androidx.compose.runtime.key(id) {
                        mk.ry.redollars.ui.BangumiWebView(
                            visible = vm.showLogin,
                            startUrl = url,
                            onBrowserChanged = { webView = it },
                            onResult = { if (vm.pageId == id) vm.onLoggedIn(it) },
                            onGuest = { if (vm.pageId == id) vm.onGuestPage() },
                            onError = { if (vm.pageId == id) vm.failLogin("页面加载失败，请重试", temporary = true) },
                            onLog = vm::externalLog,
                            onPostResult = vm::onWebPostResult,
                            onAuthToken = { token, state ->
                                if (vm.pageId == id) vm.onAuthorization(token, state)
                            },
                            onIgnoreList = { if (vm.pageId == id) vm.onIgnoreUsers(it) },
                            modifier = Modifier.align(Alignment.TopStart),
                        )
                    }

                    if (vm.showLogin) {
                        FilledTonalIconButton(
                            onClick = vm::dismissLogin,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .statusBarsPadding()
                                .padding(8.dp),
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "取消登录")
                        }
                    }
                }
            }

            if (vm.resend != null) {
                val echo = vm.possibleEcho
                AlertDialog(
                    onDismissRequest = vm::dismissResend,
                    title = { Text(if (echo == null) "确认重新发送？" else "发现相同消息") },
                    text = { Text(if (echo == null) "上一次发送尚未确认，重发可能会产生重复消息。"
                        else "聊天记录里已有相同内容，建议先查看原消息。") },
                    dismissButton = {
                        TextButton(onClick = {
                            vm.dismissResend()
                            if (echo != null) vm.pendingJumpId = echo
                        }) { Text(if (echo != null) "查看消息" else "取消") }
                    },
                    confirmButton = {
                        TextButton(enabled = webView != null, onClick = {
                            val browser = webView ?: return@TextButton
                            vm.confirmResend()?.let { browser.evaluateJavascript(buildPostJs(it), null) }
                        }) { Text("仍然重发") }
                    },
                )
            }

            lightbox?.let { images ->
                Lightbox(
                    images = images,
                    onDismiss = { lightbox = null },
                    onSaveSticker = if (vm.authReady) vm::addFavorite else null,
                )
            }
        }
    }
}

/** Send only from the verified Bangumi document. Never forward page content to logs. */
private fun buildPostJs(post: ChatViewModel.PendingPost): String {
    val msg = org.json.JSONObject.quote(post.body)
    return """
        (async function(){
          const report = result => AndroidPost.postMessage(JSON.stringify({id:"${post.id}", result}));
          try {
            const hash = document.querySelector('input[name=formhash]')?.value;
            if (location.origin !== "${mk.ry.redollars.net.Config.BGM_HOST}" ||
                Number(CHOBITS_UID) !== ${post.uid} || !hash) return report("expired");
            const response = await fetch('/dollars?ajax=1', {
              method: 'POST', credentials: 'same-origin',
              headers: {'X-Requested-With': 'XMLHttpRequest'},
              body: new URLSearchParams({message: $msg, formhash: hash})
            });
            if (response.status === 401 || new URL(response.url).pathname === "/login")
              return report("expired");
            if (!response.ok) return report("unknown");
            const data = await response.json();
            report(data.status === "ok" ? "sent" : data.status ? "rejected" : "unknown");
          } catch (e) { report("unknown"); }
        })();
    """.trimIndent()
}
