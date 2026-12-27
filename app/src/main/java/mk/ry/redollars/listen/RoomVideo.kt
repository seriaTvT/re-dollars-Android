package mk.ry.redollars.listen

/** A repeated request for the same source is a new room item. */
internal data class VideoKey(val record: Long, val start: Long, val video: String)
internal data class VideoReport(val key: VideoKey, val state: Int)

internal fun RoomState.videoKey(): VideoKey? {
    val track = current ?: return null
    val video = track.youtubeVideoId() ?: return null
    return VideoKey(track.id, startedAtMs ?: return null, video)
}

internal fun Snapshot.videoPosition(key: VideoKey, now: Long): Long? {
    if (key != state.videoKey()) return null
    return position(now).takeIf { it < (state.current?.durationMs ?: 0) }
}

// Only integer state codes cross the WebView boundary. No native JS interface,
// credentials, chat HTML, stream URLs or user-controlled titles are injected.
internal object RoomVideo {
    const val LOADING = -1
    const val ENDED = 0
    const val PLAYING = 1
    const val PAUSED = 2
    const val BUFFERING = 3
    const val BLOCKED = 6
    const val TIMEOUT = -1000

    fun label(state: Int): String = when (state) {
        PLAYING -> "跟随房间播放中"
        PAUSED -> "已暂停，继续播放时将对齐房间"
        BUFFERING -> "正在缓冲…"
        ENDED -> "视频已结束，等待房间换曲"
        BLOCKED, 5 -> "点按视频中的播放按钮继续"
        LOADING -> "正在加载 YouTube 播放器…"
        -101, -150 -> "此视频不允许嵌入播放"
        -100 -> "视频已下架或不可见"
        -153 -> "YouTube 未能验证播放器来源"
        TIMEOUT -> "播放器加载超时，请检查网络"
        else -> "播放器加载失败，请重试或打开原站"
    }

    fun html(id: String, positionMs: Long, volume: Int): String {
        require(Regex("[A-Za-z0-9_-]{11}").matches(id))
        return """
            <!doctype html><html><head>
            <meta name="viewport" content="width=device-width,initial-scale=1">
            <meta name="referrer" content="strict-origin-when-cross-origin">
            <style>body,html,#player{width:100%;height:100%;margin:0;border:0;background:black;overflow:hidden}</style>
            </head><body><div id="player"></div><script>
            let player, ready=false, blocked=false, failure=0, lastSeek=-10000;
            let volume=${volume.coerceIn(0,100)};
            function resizePlayer() {
              if (innerHeight <= 0) return;
              document.body.style.height = innerHeight+"px";
              document.getElementById("player").style.height = innerHeight+"px";
            }
            window.addEventListener("resize", resizePlayer);
            resizePlayer();
            let halted=false;
            function haltRoom() {
              halted=true;
              if (ready) player.pauseVideo();
            }
            document.addEventListener("visibilitychange",()=>{if(document.hidden) haltRoom()});
            function onYouTubeIframeAPIReady() {
              player = new YT.Player("player", {
                width:"100%",height:"100%",videoId:"$id",
                playerVars:{playsinline:1,controls:1,fs:0,origin:location.origin,start:${positionMs.coerceAtLeast(0)/1000}},
                events:{
                  onReady:e=>{
                    resizePlayer();
                    ready=true;
                    e.target.setVolume(volume);
                    if (!halted && !document.hidden) e.target.playVideo();
                  },
                  onStateChange:e=>{
                    if (e.data===1) {
                      if (document.hidden) { haltRoom(); return; }
                      blocked=false;
                    }
                  },
                  onAutoplayBlocked:()=>{blocked=true},
                  onError:e=>{failure=-Math.abs(Number(e.data)||5)}
                }
              });
            }
            function syncRoom(target, level) {
              if (failure) return failure;
              if (!ready) return -1;
              if (volume!==level) { volume=level; player.setVolume(level); }
              const state=player.getPlayerState();
              if (blocked && state!==1) return 6;
              if (state===1 && performance.now()-lastSeek>=2000 &&
                  Math.abs(player.getCurrentTime()-target/1000)>1.5) {
                lastSeek=performance.now();
                player.seekTo(target/1000,true);
              }
              return state;
            }
            </script><script src="https://www.youtube.com/iframe_api" onerror="failure=-1000"></script>
            </body></html>
        """.trimIndent()
    }
}
