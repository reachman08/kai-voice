# KaiVoice pre-send test checklist

Created 2026-12-22 after the user rightly pointed out that Kai + Gemini + Groq
review was not catching real failures before an APK was sent. Kai promised:
check every failure case from the user's diagnostic logs before sending,
verify boundary cases in code tests, and do not send if review catches a
problem. Real-device testing is still not possible here; never claim it was.

Before sending any new APK, walk this list and record pass/fail for each item
in the build report. If any item fails or cannot be verified, fix it or say
plainly what is unverified — do not send silently.

## Recording / transcription (from 7.5 log, 2026-12-22 00:16–00:19 JST)
- [ ] Short pre-roll (< 2048 samples, e.g. 1920) does not throw
      ArrayIndexOutOfBounds in pitch analysis; recording continues.
- [ ] WAV output validated (even PCM bytes, RIFF/data lengths, sample rate);
      `wavBytes`/`wavOk` appear in the diagnostic log.
- [ ] Empty transcription with owner-voice evidence retries the same
      recording: strong re-transcription, then a differently-configured
      request; `finishReason` logged on empty responses.
- [ ] Transcription prompt stays short; a close voice is transcribed as
      heard even if ambiguous. Pause-confirmation and yes/no modes stay strict.
- [ ] HTTP 503 from Gemini retries on the same recording and does not drop
      the command silently.

## YouTube control (from 7.2–7.5 logs)
- [ ] "유튜브 열어줘" opens YouTube paused and does not auto-play or scroll.
- [ ] "아래로 내려줘" (and short forms "아래로 내려", "내려") scrolls exactly
      once per utterance, ~45% of screen height; next command still heard.
- [ ] "화면 재생해줘" and variants ("가운데 화면 재생해 줘",
      "앞에 보이는 가운데 화면 재생해 줘", "유튜브 열어서 가운데 보이는
      화면 재생해줘") play the centre video locally, release the paused-hold,
      and show completion only after playback actually starts.
- [ ] If centre click does not start playback, extra play-key sends and a
      re-click are attempted before reporting failure.
- [ ] "일시정지" is top priority and works during playback; video dialogue
      in any language does not execute commands.
- [ ] "유튜브 홈 화면으로 가" taps Home; if the Home label is not found,
      bottom-left coordinate tap is tried before falling back to the agent.
- [ ] "스킵 버튼 눌러줘" works locally; no-action `done` from the agent is
      blocked; playback only on explicit instruction, never auto-resume.
- [ ] After every command, re-listening actually resumes (no silent drop).

## Standing user requirements
- [ ] Quiet unless spoken to: no beeps, no spoken replies, speech bubbles only.
- [ ] Top pill bubble sits just below the punch-hole camera; no bottom bubble.
- [ ] Stop stays stopped until the user restarts; popup tap toggles
      green/red and hides on stop; status light colours correct.
- [ ] Selected language is fixed (Korean selection listens/replies in Korean).
- [ ] Payment / deletion / sending still ask the user's permission first.
- [ ] API-key saved state is unambiguous (masked key + save time + test button).
- [ ] No battery-optimization settings item or guidance bubble (7.5 request).

## Build verification
- [ ] `./build.sh` succeeds; aapt2 badging shows expected package,
      versionName/versionCode; apksigner verify passes.
- [ ] Unit tests for the changed logic pass (name them in the report).
- [ ] Warn the user if the signing key changed and overwrite install may
      require uninstall/reinstall (settings/API key re-entry).
- [ ] Release tag, if any, matches the then-current version only, and only
      after the user confirms that version works on their phone.

## 7.7 additions (from 7.6 log, 2026-12-22 00:34 JST)
- [ ] Centre video tap uses accessibility-tree large-card candidates
      nearest screen centre, tried in order, not a fixed 45% coordinate.
- [ ] Search phrases ("로또 1등 후기", "○○ 검색해줘") open YouTube search
      locally instead of going to the agent.
- [ ] Risky-action (deletion) confirmation asked once per goal.

## 7.8 additions (cursor request, 2026-12-22 00:38 JST)
- [ ] Overlay cursor moves from its current position (popup / last
      click) to the target video/button centre with a smooth animation,
      then clicks with a visible pulse; no instant fixed-coordinate tap.
- [ ] Cursor applies to centre video, YouTube Home tab, skip button,
      agent element click and click_xy, long-click, and text-field tap.
- [ ] Scroll/swipe: cursor travels to the start point and follows the path.
- [ ] Cursor overlay is not touchable, does not block the click, fades
      out when idle, and reappears at its last position for the next move.

## 7.9 additions (from 7.8 log, 2026-12-22 00:52–00:55 JST)
- [ ] Control-verb sentences (닫아/종료/재생/일시정지/뒤로/홈/스크롤)
      are never treated as a YouTube search query, on any entry path
      (heard candidates, AI correction, typed input, agent entry).
- [ ] "유튜브 닫아줘" / "앱 닫아" / "검색이 아니고 유튜브 닫아"
      pause media and go Home locally; no search is opened.
- [ ] "앞에 보이는 화면 재생" (bare 재생 ending) plays the centre
      video locally; it is not searched.
- [ ] "뒤로 가기" executes exactly one local back action; the agent
      loop also caps back/home at once per goal.
- [ ] Search still works for explicit "○○ 검색해줘" and pure noun
      phrases ("로또 1등 후기") with no control words.

## 8.0 additions (cursor size request, 2026-12-22 01:00 JST)
- [ ] Cursor arrow, click pulse, shadow, and overlay window are all
      scaled to ~70% of the 7.8 size (SCALE=0.7, TIP 10dp→7dp,
      window 56dp→39dp); tip still lands exactly on the click point
      (service window placement uses the same TIP_DP).
- [ ] Cursor movement/click behaviour unchanged from 7.8; no other
      logic touched in this version.
