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
      recording (strong re-transcription, then a third
      differently-configured request if still empty);
      `finishReason` logged on empty responses.
- [ ] Transcription prompt stays short; a close voice is transcribed as
      heard even if ambiguous. Pause-confirmation and yes/no modes stay strict.
- [ ] Server errors (500/502/503/504) retry on the same recording
      (up to two more times) and do not drop the command silently.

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

## 8.1 additions (scroll count request, 2026-12-22 01:11 JST)
- [ ] "아래로 두번 내려" / "아래로 두 번 내려" / "아래로 두 칸 내려"
      scroll exactly twice with an interval between gestures; the
      completion bubble shows the actual count ("2번 내렸어요.").
- [ ] "세번 내려", "위로 두번 올려", "위로 세 칸 올려" work the same
      (up direction included); digit forms ("3번", "2칸") parse too.
- [ ] Korean numerals parse: 한/두/세/네/다섯/여섯/일곱/여덟/아홉/열,
      열한~열아홉, 스물, with 번/회/칸; "이번" is not read as a count.
- [ ] No count spoken -> exactly one scroll, as before (6.1 rule);
      never scroll before instructed or beyond the instructed count.
- [ ] Agent loop scroll guard allows up to the instructed count and
      blocks beyond it; compound goals keep the same limit.
- [ ] Count is capped at 20; stop request interrupts remaining scrolls;
      repeated gesture failure stops instead of looping.
- [ ] Korean transcription/correction prompts carry short command
      examples and vocabulary hints (검색창, 일시정지, 아래로 두번/두 칸
      내려, 홈 화면, 스킵 버튼, 가운데 영상) without lengthening the
      rule list that caused empty transcriptions in 7.6.
- [ ] Misrecognition dictionary fixes 설치창/서치창->검색창 (not in
      app-install context), 유투브->유튜브, 일시 정지->일시정지 etc.,
      applied after transcription and at candidate cleanup; search
      terms/proper nouns are not rewritten.

## 8.2 additions (from 8.1 log, 2026-12-22 01:31-01:32 JST)
- [ ] Shorts/fullscreen: pause uses one centre tap after confirming
      playback is playing; media pause key is not sent repeatedly
      (8.1 log: hold loop repeated the key 77 times, still playing).
- [ ] Already paused: no tap and no key (centre tap would toggle play).
- [ ] Regular video/music: existing media key, sent once, then playback
      state verified; completion bubble only after paused is confirmed,
      failure bubble if still playing.
- [ ] Paused-hold loop attempts at most once per playback episode;
      after a verified stop, a later autoplay episode may attempt once
      again. No 0.7s repeated key sends.
- [ ] Explicit "일시정지" during Shorts playback pauses; saying it
      again while paused does not resume playback.
- [ ] Own centre tap is not mistaken for manual touch that clears the
      paused-hold.
- [ ] Close app from Shorts pauses once (centre tap) before going Home,
      so the tap cannot land on the home screen.

## 8.3 additions (model dispersion + quota + repetition, 2026-12-22)
- [ ] Call counts are NOT reduced (user instruction): MAX_STEPS stays
      20, transcription server-error retries, empty-transcription
      retries, correction calls, invalid/wait/empty-done re-asks all
      keep their original counts.
- [ ] Model dispersion: transcription uses `gemini-3.1-flash-lite`,
      agent/correction/vision/key-test use `gemini-3.5-flash-lite`.
      On 429/503/404 from one model, only that model is recorded in
      cooldown (429: server delay/default 60s; 503: 20s; 404: 30min)
      and the same request immediately switches to the other model.
- [ ] Per-model cooldown (until + kind) is persisted and restored on
      app restart; a single cooling model does not block commands.
      Only when ALL models are cooling is it a full cooldown: no
      network call, remaining-time bubble (quota vs busy wording by
      earliest-recovering model), at most once per 10s unless forced.
- [ ] Optional Groq key in settings (masked status, save/delete,
      stored only on phone). With a key, when Gemini transcription
      is blocked by quota/busy on all models, the same recording is
      transcribed by Groq Whisper (`whisper-large-v3-turbo`,
      multipart, Bearer auth, browser User-Agent); Groq 429/503
      records its own cooldown. Without a key, Gemini only.
      Pause-probe gets no Whisper prompt hint (no hallucinated pause).
- [ ] During full cooldown (and no Groq fallback) listening switches
      to the phone SpeechRecognizer and only simple local commands
      run: 일시정지, scroll (with count), YouTube/system home, app
      close (plus back/stop). Other commands are not executed and do
      not call the API; after cooldown, Gemini transcription resumes
      automatically on the next listen.
- [ ] Duplicate command guard: recent commands (up to 5) remembered
      for 12s, polite variants ("유튜브 열어줘"/"유튜브 열어") count
      as the same command, A-B-A repeats are blocked, blocked
      attempts do not extend the window. Scroll/pause/back/stop stay
      exempt so saying them again still works once each time.
      Checked once at entry (voice/typed/corrected), not again inside
      dispatch, so a command never blocks itself.
- [ ] Unit tests: ApiCooldown (retry-delay parsing incl. Groq
      "try again in Ns", clamp, expiry, restore, remaining format),
      CommandGuard (duplicate, variants, A-B-A, window expiry,
      exemptions, eviction), ModelRouter (candidate order, per-model
      cooldown, all-cooling only when both cooling, earliest
      remaining/kind, restore, clear), Groq multipart body fields.

## 8.4 additions (Groq key test button, 2026-12-22)
- [ ] Groq key test button sits between save and delete, green like
      the Gemini test button; disabled/faded when no Groq key saved.
- [ ] Test uses the SAVED key only: unsaved input change asks to
      save first; no key shows the not-saved message.
- [ ] Test call is GET /openai/v1/models (Bearer + browser UA),
      does not consume transcription quota; button disabled with
      "testing" label while running, restored after.
- [ ] Result bubble/status/log: success shows masked key; failure
      reason in plain Korean (wrong key / quota with wait time /
      server busy / connection blocked / network). Quota failure
      records Groq cooldown; success clears it.

## 8.5 additions (stability, 2026-12-22 log)
- [ ] Ambiguous short misrecognition ("미나이 다다") is not executed;
      bubble asks to say again and listening resumes. YouTube search
      noun phrases still search.
- [ ] Agent type/set_text/clear_text and send/submit clicks are
      blocked unless the goal explicitly asks to type/search/send.
- [ ] Risky confirmation: empty transcription at most twice, then
      cancelled and normal listening resumes; no infinite confirm.
- [ ] No voice enrollment (enrolledPitch=-1): settings shows the
      enrollment guide bubble once only.

## 8.6 additions (Groq agent sharing, approved 2026-12-22)
- [ ] With a Groq key saved, agent screen judgment alternates
      Gemini/Groq per step; Groq uses chat completions
      `openai/gpt-oss-120b` with the same system prompt and the
      same JSON action format (response_format json_object).
- [ ] On failure (quota/busy/error) from one provider, the same
      step immediately switches to the other provider; call count
      is not reduced. Both failing surfaces the quota error first.
- [ ] Groq cooldowns are separate for transcription vs agent;
      one cooling does not block the other. No Groq key -> Gemini
      only, unchanged behaviour.
- [ ] Diagnostic log records provider order and switching
      (`화면 판단 제공자 순서`, `화면 판단 전환`).

## 8.7 additions (speed + near-teleport cursor, approved 2026-12-22)
- [ ] Cursor move duration is 80~180ms (distance-proportional),
      down from 260~700ms; click pulse still visible; cursor lands
      exactly on target before click.
- [ ] Speech-end silence before transcription: normal 800ms
      (was 1200), confirmation 650ms (was 900); commands are not
      cut off mid-sentence in normal speech.
- [ ] Re-listen delays after commands and relisten retry interval
      (500ms, was 1500ms) are shorter; listening still always
      resumes and never revives when user halted it.
- [ ] Scroll gesture 350ms (was 600), between-count interval
      250ms (was 700); scroll distance and exact count unchanged
      ("아래로 두번 내려" = exactly two).
- [ ] API call counts unchanged (user instruction).

## 8.8 additions (app classification + per-app command memory, 2026-12-22)
- [ ] App classification by package/screen clues: YouTube/Netflix/
      Disney+/Twitch etc = video; Instagram reels/TikTok = short
      video; AliExpress/Amazon/Coupang shopping/Temu = shopping;
      unknown apps use screen clues (reels vs cart/shipping).
- [ ] In shopping/general apps, "영상 재생" does not click a product
      or item and does not send play; bubble explains and suggests
      naming the video app. Agent click/media_play for a video-play
      goal in such apps is blocked too.
- [ ] In video apps, play/pause works: YouTube existing paths;
      reels/TikTok pause via center tap toggle (playing confirmed
      first), play via media key then center tap; Netflix/streaming
      uses media key only (tap would only show controls). Named
      video app ("인스타 릴스 재생해줘") opens that app then plays.
- [ ] Agent prompt carries current app classification + rule and
      per-app frequent commands; click target index validated
      (exists/visible) and label logged before clicking; cursor
      moves fast (8.7) to the exact element center.
- [ ] Continuous agent actions settle 300ms (700ms for large
      actions), down from 1200ms, so multi-step work flows.
- [ ] Per-app frequent commands: successful commands recorded per
      package (max 20/app, on-device only), top 5 fed to correction
      hint and agent prompt for that app only.
- [ ] Unit tests: AppClassifier (packages, reels/shopping clues,
      Coupang shopping vs Coupang Play, named app) and
      AppCommandMemory (per-app separation, top order, encode/
      decode roundtrip, 20 cap) pass.

## 8.9 additions (center-video ad guard, 2026-12-22 log)
- [ ] Center-video candidates whose label (text/description/viewId,
      incl. card-container siblings) contains ad/Sponsored/shopping
      clues (광고, Sponsored, 지금 쇼핑, 자세히 알아보기,
      AliExpress/Temu, ad/shopping/product card ids, CTA) are
      excluded; exclusion and each kept candidate label + safe flag
      are logged (`가운데 영상 후보 제외(광고/쇼핑)`, `label=`).
- [ ] Cursor clicks videos only, never ads: candidates without
      clear video clues are excluded even as first candidate
      (`가운데 영상 후보 제외(영상 단서 없음)`); agent click on an
      ad/shopping element in YouTube is blocked and re-chosen
      (`광고 클릭 차단`), and video-play click_xy/long_click_xy
      in YouTube is blocked (target cannot be verified).
- [ ] No safe candidate -> nothing is tapped (no fixed-coordinate
      fallback); bubble explains instead of clicking an ad.
- [ ] After a candidate tap, if foreground is not YouTube, stop
      immediately, press Back once, log leftPkg/back/fg, bubble
      explains; no next candidate and no further play keys.
      Same guard inside the playback-confirm loop.
- [ ] Playback not confirmed -> next candidate only if it is a
      safe candidate (clear video clues: 조회수/views/duration),
      still on the YouTube feed (not watch screen), and that
      candidate still exists on the current screen; otherwise stop
      candidate tapping. Player re-tap uses the current player
      surface center, never the old feed coordinates.
- [ ] Above/center/below distinction: "위에 보이는 영상" taps only
      the top-half safe candidate (topmost first), "중앙/가운데 영상"
      only the middle-third safe candidate (closest to center
      first), "아래 영상" only the bottom-half safe candidate
      (bottommost first); if none in that zone, nothing elsewhere
      is tapped. No position word = any safe candidate. Position
      is logged (`영상 위치 지시=`).
- [ ] Unit tests: CenterVideoGuard (ad/shopping exclusion,
      positionOf top/bottom/center, inPosition halves,
      safe-next requires video clues, empty label not safe-next,
      watch-screen detection, label summarize) pass.
- [ ] Real-device check needed: YouTube "영상 재생해줘" with an ad
      card near center does not open AliExpress/shopping; normal
      center video still plays; diagnostic log shows candidate
      labels. (Not tested on a real device by the builder.)

## 9.0 additions (scroll up recognition + small scroll, 2026-12-22)
- [ ] "위로 올려" / "위로 올려줘" / "화면 위로 올려주세요" scroll up
      locally exactly once per utterance; transcription/correction
      hints (Gemini + Groq Whisper + phone recognizer biasing) carry
      위로 올려/위로 올려줘 alongside 아래로 내려줘, and KoreanFix
      repairs 위로 올러줘-type misrecognitions.
- [ ] "조금만 내려" / "조금만 올려" / "살짝 내려줘" / "살짝 올려줘"
      scroll only ~15% of screen height (normal scroll stays ~45%);
      completion bubble says 조금만 내렸어요/올렸어요.
- [ ] Small scroll combines with count: "조금만 두번 내려",
      "조금만 세번 올려" move ~15% each time, exactly the spoken
      count; diagnostic log shows small=true fraction=0.15 count.
- [ ] Agent-path scroll (scroll_down/scroll_up/swipe/vertical
      swipe_xy) also respects the small fraction and direction;
      a vertical swipe_xy opposite to the spoken direction is blocked.
- [ ] "조금만 기다렸다 아래로 내려" is a normal scroll (기다림의
      조금만은 작은 이동이 아님); volume/brightness/photo-upload
      "올려줘" is not treated as screen scroll; "내려가자/올려가자"
      conversation still does not scroll.
- [ ] Unit tests: ScrollIntent direction/small/fraction, count
      combination, volume/upload/conversation exclusions, and
      KoreanFix scroll variants pass (31 checks).
- [ ] Real-device check needed: YouTube "위로 올려" is heard and
      scrolls up; "조금만 내려/올려" moves visibly less than normal.
      (Not tested on a real device by the builder.)

## 9.1 additions (video-sound onset pause fix, 2026-12-22 log)
- [ ] Onset alone never pauses: loud video sound (pitch 150~158Hz
      vs enrolled 114Hz, diff 4.7~5.7 semitones) does not pause
      playback; only owner-pitch evidence (diff <=3.5 semitones with
      >=2 matched frames, or <=2.5 with >=1) allows onset pause.
      Very-proximal volume alone no longer pauses.
- [ ] Pitch evidence uses median pitch diff, not matched-frame count
      alone (matched = within 6 semitones, so video voices match
      many frames); diff >4.0 semitones is pitchMismatch and the
      utterance is not executed as an owner command.
- [ ] Empty transcription / no command (noCommand,
      weakOwnerEvidence, noSpeech, recognizerEmpty,
      pauseProbeNotPause, transcribeError/Quota) auto-resumes media
      that was playing before the listen pause (PLAY key, then
      center tap only if still paused in YouTube); explicit pause,
      app move, scroll and other real commands do not auto-resume,
      and neither does an active YouTube paused-hold.
- [ ] For 6s after explicit play is confirmed (center video, media
      command, agent media_play, auto-resume), video-sound onset is
      ignored: recorder learns baseline during the grace (owner-pitch
      speech still starts), and pauseMediaForListening blocks with
      `onset 일시정지 차단 reason=playGrace`. A spoken "일시정지"
      in the grace still pauses via the explicit command path.
- [ ] Video volume: if media volume is >=70% at explicit play, or
      video sound is captured very loud on the mic (maxRms >=0.20
      with pitch mismatch), media volume is lowered to 40%
      (`영상 볼륨 40%로 내림` log + bubble); already <=40% is left
      alone, and normal volume is not changed.
- [ ] Unit tests: OnsetPauseGuard pitch match/mismatch (114 vs
      107/126 owner, 150/158 video), grace window/remaining,
      shouldPauseOnOnset, shouldAutoResume reasons, volume
      lower/step calculation pass.
- [ ] Real-device check needed: say "영상 재생" once; video keeps
      playing past 2s without pausing; diagnostic log shows no
      speechOnset pause from video sound. (Not tested on a real
      device by the builder.)

## 10.0 additions (NoahVoice 방식, 2026-12-24)
- [x] Groq 키 있으면 Whisper 우선 전사, 실패/빈 결과 시 Gemini 폴백.
      단순 명령 로컬 즉답 유지, API 호출 횟수 줄이지 않음.
- [x] 소음 게이트: NS/AEC 기존 연결 유지, 적응형 임계값
      미디어 중 2.2배/아닐 때 1.65배, 평평한 소음·짧은 클릭 차단
      (주인 음높이 증거 있으면 통과), 미디어 중 발화 3.5초 제한.
- [x] 앱별 프로필: 숏폼 가운데 탭, YouTube·음악 OS 미디어 키,
      잠금/화면 꺼짐 OS 미디어 키만 (중앙 탭 금지).
- [x] Unit tests: NoiseGate/AppProfile 17 checks pass.
- [ ] Real-device check needed: Whisper 우선 인식 속도/정확도,
      영상 재생 중 명령, 잠금 화면 재생/일시정지.
      (Not tested on a real device by the builder.)
