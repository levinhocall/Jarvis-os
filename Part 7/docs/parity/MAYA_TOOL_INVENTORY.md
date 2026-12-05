# Maya dispatcher catalog → JARVIS source inventory

**Source pin:** JARVIS `main` `2c43aa807e91d4e7ea2bf9222e879689d80d90ca` (locally available tracked ref and GitHub main lookup agreed). Paths below are Kotlin files under `Part 7/app/src/main/java/com/jarvis/assistant`. Baseline: 308 distinct snake-case entries in section 2 of the supplied catalog, in listed order. Numerical positions are catalog order, not source line numbers. The catalog mixes user tools, internal protocol keys, and labels; 308 does not mean 308 working tools.

**Classification:** **Exact-source** = exact identifier in ToolRegistry or live provider schema and an explicit source handler; not runtime or equivalent semantics. **Documented alias** = explicit JARVIS registry alias only. **Bounded analogue** = named source route/operation with a different contract or reduced scope; not counted as exact, and not an alias. **Restricted** = no unrestricted implementation/reproduction; safe purpose-specific alternatives, if any, are separate. **Unverified** = no exact supported source route established by this targeted inspection; not a claim of feature absence. **N/A** = secondary dossier evidences transport/implementation glue, not a user tool. No runtime test run, and no copying of private endpoints, secrets, actions, or reproduction details.

| Ordinal | Catalog identifier | Class | Source or reason |
|---:|---|---|---|
| 1 | `add_calendar_event` | Unverified | No exact supported route established in this first-pass source check. |
| 2 | `add_favorite` | Unverified | No exact supported route established in this first-pass source check. |
| 3 | `add_holding` | Unverified | No exact supported route established in this first-pass source check. |
| 4 | `add_reminder` | Unverified | No exact supported route established in this first-pass source check. |
| 5 | `adjust_volume` | Bounded analogue | CommandExecutor:51 → relative volume operation; no matching registry identifier. |
| 6 | `agent_status` | Unverified | No exact supported route established in this first-pass source check. |
| 7 | `analyze_stock` | Unverified | No exact supported route established in this first-pass source check. |
| 8 | `answer_call` | Unverified | No exact supported route established in this first-pass source check. |
| 9 | `args_json` | N/A | Dossier track 05 § wrapper stripping: argument transport field, not operator-facing tool. |
| 10 | `arm_guard` | Unverified | No exact supported route established in this first-pass source check. |
| 11 | `arm_only` | Unverified | No exact supported route established in this first-pass source check. |
| 12 | `ask_my_pc` | Unverified | No exact supported route established in this first-pass source check. |
| 13 | `attend_mode` | Unverified | No exact supported route established in this first-pass source check. |
| 14 | `backup_status` | Unverified | No exact supported route established in this first-pass source check. |
| 15 | `blocked_by_os` | Unverified | No exact supported route established in this first-pass source check. |
| 16 | `blocked_by_policy` | Unverified | No exact supported route established in this first-pass source check. |
| 17 | `boss_name` | Unverified | No exact supported route established in this first-pass source check. |
| 18 | `browser_search` | Unverified | No exact supported route established in this first-pass source check. |
| 19 | `business_profile` | Unverified | No exact supported route established in this first-pass source check. |
| 20 | `call_my_pc` | Unverified | No exact supported route established in this first-pass source check. |
| 21 | `call_speaker` | Unverified | No exact supported route established in this first-pass source check. |
| 22 | `cancel_agent_task` | Unverified | No exact supported route established in this first-pass source check. |
| 23 | `cancel_coding` | Unverified | No exact supported route established in this first-pass source check. |
| 24 | `cancel_marketing` | Unverified | No exact supported route established in this first-pass source check. |
| 25 | `cancel_mission` | Bounded analogue | MissionEngine:1122; mission-ID cancellation path, not an exact catalog dispatcher contract. |
| 26 | `cancel_recording` | Unverified | No exact supported route established in this first-pass source check. |
| 27 | `cancel_research` | Unverified | No exact supported route established in this first-pass source check. |
| 28 | `cancel_scheduled_task` | Unverified | No exact supported route established in this first-pass source check. |
| 29 | `cancel_sos` | Unverified | No exact supported route established in this first-pass source check. |
| 30 | `carrom_play_for_me` | Unverified | No exact supported route established in this first-pass source check. |
| 31 | `carrom_resign` | Unverified | No exact supported route established in this first-pass source check. |
| 32 | `carrom_start` | Unverified | No exact supported route established in this first-pass source check. |
| 33 | `chess_analyze` | Unverified | No exact supported route established in this first-pass source check. |
| 34 | `chess_lesson` | Unverified | No exact supported route established in this first-pass source check. |
| 35 | `chess_move` | Unverified | No exact supported route established in this first-pass source check. |
| 36 | `chess_resign` | Unverified | No exact supported route established in this first-pass source check. |
| 37 | `chess_start` | Unverified | No exact supported route established in this first-pass source check. |
| 38 | `chess_undo` | Unverified | No exact supported route established in this first-pass source check. |
| 39 | `coding_status` | Unverified | No exact supported route established in this first-pass source check. |
| 40 | `competitor_research` | Unverified | No exact supported route established in this first-pass source check. |
| 41 | `content_calendar` | Unverified | No exact supported route established in this first-pass source check. |
| 42 | [redacted #42] | Restricted | unrestricted remote control; excluded from functional parity. |
| 43 | `copy_photos_to_folder` | Unverified | No exact supported route established in this first-pass source check. |
| 44 | `create_code_project` | Unverified | No exact supported route established in this first-pass source check. |
| 45 | `create_content` | Unverified | No exact supported route established in this first-pass source check. |
| 46 | `create_document` | Unverified | No exact supported route established in this first-pass source check. |
| 47 | `create_skill` | Unverified | No exact supported route established in this first-pass source check. |
| 48 | `create_website` | Unverified | No exact supported route established in this first-pass source check. |
| 49 | `created_at` | Unverified | No exact supported route established in this first-pass source check. |
| 50 | `cue_his_laugh` | Unverified | No exact supported route established in this first-pass source check. |
| 51 | `current_chat` | Unverified | No exact supported route established in this first-pass source check. |
| 52 | `deep_research` | Unverified | No exact supported route established in this first-pass source check. |
| 53 | `delegate_task` | Unverified | No exact supported route established in this first-pass source check. |
| 54 | `delete_file` | Unverified | No exact supported route established in this first-pass source check. |
| 55 | `delete_website` | Unverified | No exact supported route established in this first-pass source check. |
| 56 | `deploy_website` | Unverified | No exact supported route established in this first-pass source check. |
| 57 | `disarm_guard` | Unverified | No exact supported route established in this first-pass source check. |
| 58 | `draft_review_reply` | Unverified | No exact supported route established in this first-pass source check. |
| 59 | `draw_on_whiteboard` | Unverified | No exact supported route established in this first-pass source check. |
| 60 | `drive_share_link` | Unverified | No exact supported route established in this first-pass source check. |
| 61 | `drive_upload_file` | Unverified | No exact supported route established in this first-pass source check. |
| 62 | `duet_call_pc` | Unverified | No exact supported route established in this first-pass source check. |
| 63 | `edit_photo` | Unverified | No exact supported route established in this first-pass source check. |
| 64 | `end_call` | Unverified | No exact supported route established in this first-pass source check. |
| 65 | `end_pc_call` | Unverified | No exact supported route established in this first-pass source check. |
| 66 | `enroll_face` | Unverified | No exact supported route established in this first-pass source check. |
| 67 | `enroll_voice` | Bounded analogue | VoiceEnrollmentActivity:37; first-party user-driven enrollment UI, not autonomous enrollment. |
| 68 | `export_backup` | Unverified | No exact supported route established in this first-pass source check. |
| 69 | [redacted #69] | Restricted | destructive device operation; excluded from functional parity. |
| 70 | `fill_form` | Unverified | No exact supported route established in this first-pass source check. |
| 71 | `find_contact` | Unverified | No exact supported route established in this first-pass source check. |
| 72 | `find_tool` | Unverified | No exact supported route established in this first-pass source check. |
| 73 | `find_tool_miss` | N/A | Dossier track 05 § unknown-tool suggestion: telemetry/recovery marker, not operator-facing tool. |
| 74 | `forget_face` | Unverified | No exact supported route established in this first-pass source check. |
| 75 | `generate_image` | Exact-source | GeminiLiveWebSocket:347 schema; JarvisConversationService:2558 handler. Requires enabled image provider; local gallery save, not automatic sharing. |
| 76 | `generate_n8n_workflow` | Unverified | No exact supported route established in this first-pass source check. |
| 77 | `generate_quote_image` | Unverified | No exact supported route established in this first-pass source check. |
| 78 | `get_battery_status` | Bounded analogue | OfflineReflexExecutor:179; battery status helper, not an exact dispatcher contract. |
| 79 | `get_current_time` | Unverified | No exact supported route established in this first-pass source check. |
| 80 | `get_date` | Unverified | No exact supported route established in this first-pass source check. |
| 81 | `get_location` | Unverified | No exact supported route established in this first-pass source check. |
| 82 | `get_lock_state` | Unverified | No exact supported route established in this first-pass source check. |
| 83 | `get_news` | Unverified | No exact supported route established in this first-pass source check. |
| 84 | `get_now_playing` | Unverified | No exact supported route established in this first-pass source check. |
| 85 | `get_stock_history` | Unverified | No exact supported route established in this first-pass source check. |
| 86 | `get_stock_quote` | Unverified | No exact supported route established in this first-pass source check. |
| 87 | `get_time` | Unverified | No exact supported route established in this first-pass source check. |
| 88 | `get_weather` | Unverified | No exact supported route established in this first-pass source check. |
| 89 | `github_agent_edit` | Unverified | No exact supported route established in this first-pass source check. |
| 90 | `github_clone_repo` | Unverified | No exact supported route established in this first-pass source check. |
| 91 | `github_create_issue` | Unverified | No exact supported route established in this first-pass source check. |
| 92 | `github_create_pr` | Unverified | No exact supported route established in this first-pass source check. |
| 93 | `github_explain_repo` | Unverified | No exact supported route established in this first-pass source check. |
| 94 | `github_merge_pr` | Unverified | No exact supported route established in this first-pass source check. |
| 95 | `github_push_changes` | Unverified | No exact supported route established in this first-pass source check. |
| 96 | `github_share_repo` | Unverified | No exact supported route established in this first-pass source check. |
| 97 | `gitlab_create_issue` | Unverified | No exact supported route established in this first-pass source check. |
| 98 | `gitlab_write_file` | Unverified | No exact supported route established in this first-pass source check. |
| 99 | `go_back` | Bounded analogue | CommandExecutor:92; ToolRegistry:237 uses navigate_back. Not a registered alias. |
| 100 | `go_home` | Bounded analogue | CommandExecutor:101; ToolRegistry:227 uses navigate_home. Not a registered alias. |
| 101 | `go_to_sleep` | Unverified | No exact supported route established in this first-pass source check. |
| 102 | [redacted #102] | Restricted | privilege or policy override; excluded from functional parity. |
| 103 | `guide_task` | Unverified | No exact supported route established in this first-pass source check. |
| 104 | `huntercode_deploy` | Unverified | No exact supported route established in this first-pass source check. |
| 105 | `huntercode_push_github` | Unverified | No exact supported route established in this first-pass source check. |
| 106 | `huntercode_task` | Unverified | No exact supported route established in this first-pass source check. |
| 107 | `in_chrome` | N/A | Dossier track 09 § opening web pages: boolean route field, not operator-facing tool. |
| 108 | `instagram_reels` | Unverified | No exact supported route established in this first-pass source check. |
| 109 | `install_apk` | Unverified | No exact supported route established in this first-pass source check. |
| 110 | `is_group` | Unverified | No exact supported route established in this first-pass source check. |
| 111 | `keyword_research` | Unverified | No exact supported route established in this first-pass source check. |
| 112 | `kpi_log` | Unverified | No exact supported route established in this first-pass source check. |
| 113 | `lead_followup` | Unverified | No exact supported route established in this first-pass source check. |
| 114 | `learned_tools_v2` | Unverified | No exact supported route established in this first-pass source check. |
| 115 | `linear_create_issue` | Unverified | No exact supported route established in this first-pass source check. |
| 116 | `list_faces` | Unverified | No exact supported route established in this first-pass source check. |
| 117 | `list_voices` | Unverified | No exact supported route established in this first-pass source check. |
| 118 | `listen_mode` | Unverified | No exact supported route established in this first-pass source check. |
| 119 | `lock_device` | Unverified | No exact supported route established in this first-pass source check. |
| 120 | `look_at_file` | Unverified | No exact supported route established in this first-pass source check. |
| 121 | `look_at_screen` | Bounded analogue | ToolRegistry:52 uses inspect_screen; explicit MediaProjection is separate. No exact contract. |
| 122 | `look_through_camera` | Bounded analogue | NeuralLensActivity:42; first-party camera/image UI, not unattended camera control. |
| 123 | `ludo_move` | Unverified | No exact supported route established in this first-pass source check. |
| 124 | `ludo_play_for_me` | Unverified | No exact supported route established in this first-pass source check. |
| 125 | `ludo_quit` | Unverified | No exact supported route established in this first-pass source check. |
| 126 | `ludo_roll` | Unverified | No exact supported route established in this first-pass source check. |
| 127 | `ludo_start` | Unverified | No exact supported route established in this first-pass source check. |
| 128 | `make_call` | Bounded analogue | ToolRegistry:55 uses call_contact. Restricted to explicitly approved standard calls; this spelling is not an alias. |
| 129 | `manage_leads` | Unverified | No exact supported route established in this first-pass source check. |
| 130 | `marketing_plan` | Unverified | No exact supported route established in this first-pass source check. |
| 131 | `marketing_status` | Unverified | No exact supported route established in this first-pass source check. |
| 132 | `maya_agentic` | Unverified | No exact supported route established in this first-pass source check. |
| 133 | `maya_guardian_models` | Unverified | No exact supported route established in this first-pass source check. |
| 134 | `maya_settings` | Unverified | No exact supported route established in this first-pass source check. |
| 135 | `media_next` | Bounded analogue | CommandExecutor:34; bounded YouTube playback path only. |
| 136 | `media_play_pause` | Unverified | No exact supported route established in this first-pass source check. |
| 137 | `media_previous` | Bounded analogue | CommandExecutor:35; bounded YouTube playback path only. |
| 138 | `message_template` | Unverified | No exact supported route established in this first-pass source check. |
| 139 | `mission_status` | Unverified | No exact supported route established in this first-pass source check. |
| 140 | `model_pending` | Unverified | No exact supported route established in this first-pass source check. |
| 141 | `mute_mic` | Unverified | No exact supported route established in this first-pass source check. |
| 142 | `name_only_until` | Unverified | No exact supported route established in this first-pass source check. |
| 143 | `needs_input` | Unverified | No exact supported route established in this first-pass source check. |
| 144 | `needs_permission` | Unverified | No exact supported route established in this first-pass source check. |
| 145 | `next_track` | Unverified | No exact supported route established in this first-pass source check. |
| 146 | `no_boss` | Unverified | No exact supported route established in this first-pass source check. |
| 147 | `no_evidence` | Unverified | No exact supported route established in this first-pass source check. |
| 148 | `not_found` | Unverified | No exact supported route established in this first-pass source check. |
| 149 | `nothing_to_do` | Unverified | No exact supported route established in this first-pass source check. |
| 150 | `notion_append_text` | Unverified | No exact supported route established in this first-pass source check. |
| 151 | `notion_create_page` | Unverified | No exact supported route established in this first-pass source check. |
| 152 | `now_playing` | Unverified | No exact supported route established in this first-pass source check. |
| 153 | `open_app` | Exact-source | ToolRegistry:173; MissionEngine:1850. Installed-app launch only. |
| 154 | `open_app_by_name` | Unverified | No exact supported route established in this first-pass source check. |
| 155 | `open_recents` | Unverified | No exact supported route established in this first-pass source check. |
| 156 | `open_settings` | Unverified | No exact supported route established in this first-pass source check. |
| 157 | `owner_part` | Unverified | No exact supported route established in this first-pass source check. |
| 158 | `owner_turn` | Unverified | No exact supported route established in this first-pass source check. |
| 159 | `owner_untied` | Unverified | No exact supported route established in this first-pass source check. |
| 160 | `pause_media` | Bounded analogue | CommandExecutor:32; YouTube playback path only. |
| 161 | `pending_notice_day` | Unverified | No exact supported route established in this first-pass source check. |
| 162 | `photos_of_person` | Unverified | No exact supported route established in this first-pass source check. |
| 163 | `plan_served_model` | Unverified | No exact supported route established in this first-pass source check. |
| 164 | `plan_sight` | Unverified | No exact supported route established in this first-pass source check. |
| 165 | `play_answer_invite` | Unverified | No exact supported route established in this first-pass source check. |
| 166 | `play_favorite_song` | Unverified | No exact supported route established in this first-pass source check. |
| 167 | `play_find_match` | Unverified | No exact supported route established in this first-pass source check. |
| 168 | `play_invite` | Unverified | No exact supported route established in this first-pass source check. |
| 169 | `play_macro` | Unverified | No exact supported route established in this first-pass source check. |
| 170 | `play_message` | Unverified | No exact supported route established in this first-pass source check. |
| 171 | `play_move_for_me` | Unverified | No exact supported route established in this first-pass source check. |
| 172 | `play_music` | Unverified | No exact supported route established in this first-pass source check. |
| 173 | `play_song` | Unverified | No exact supported route established in this first-pass source check. |
| 174 | `play_youtube` | Bounded analogue | ToolRegistry:147 uses youtube_play, but this spelling is not a registered alias. |
| 175 | `post_photo_to_social` | Unverified | No exact supported route established in this first-pass source check. |
| 176 | `post_story` | Unverified | No exact supported route established in this first-pass source check. |
| 177 | `post_to_social` | Unverified | No exact supported route established in this first-pass source check. |
| 178 | `press_keys` | Restricted | No unrestricted key injection or interaction with protected controls in the scoped parity path. |
| 179 | `previous_track` | Unverified | No exact supported route established in this first-pass source check. |
| 180 | `publish_content` | Unverified | No exact supported route established in this first-pass source check. |
| 181 | `publish_to_github` | Unverified | No exact supported route established in this first-pass source check. |
| 182 | `read_notifications` | Bounded analogue | ToolRegistry:248 uses read_unread_notifications; first-party NotificationHistoryActivity:49. Distinct contract; private content requires permission. |
| 183 | `read_page` | Unverified | No exact supported route established in this first-pass source check. |
| 184 | `read_screen_elements` | Bounded analogue | ToolRegistry:52 uses inspect_screen, bounded non-editable visible controls. No exact alias. |
| 185 | `read_screen_text` | Bounded analogue | Bounded visible semantic screen reading is present; ToolRegistry:52 uses inspect_screen. No exact label or protected data parity. |
| 186 | `read_url` | Unverified | No exact supported route established in this first-pass source check. |
| 187 | `recall_memory` | Bounded analogue | CommandExecutor:79; ToolRegistry:271 uses query_recall_core. Exact API/recall semantics not established. |
| 188 | `record_macro` | Unverified | No exact supported route established in this first-pass source check. |
| 189 | `record_screen` | Restricted | Recording requires specific affirmative Android consent and visible control; existing screen-share route is not recording parity. |
| 190 | `record_video` | Unverified | No exact supported route established in this first-pass source check. |
| 191 | `reel_editor` | Unverified | No exact supported route established in this first-pass source check. |
| 192 | `refused_unsure` | Unverified | No exact supported route established in this first-pass source check. |
| 193 | `reject_call` | Unverified | No exact supported route established in this first-pass source check. |
| 194 | `remember_fact` | Bounded analogue | CommandExecutor:77; explicit MemoryManager write, not an exact dispatcher contract. |
| 195 | `remove_favorite` | Unverified | No exact supported route established in this first-pass source check. |
| 196 | `remove_holding` | Unverified | No exact supported route established in this first-pass source check. |
| 197 | `remove_voice` | Unverified | No exact supported route established in this first-pass source check. |
| 198 | `reply_to_voice_note` | Unverified | No exact supported route established in this first-pass source check. |
| 199 | `resume_media` | Bounded analogue | CommandExecutor:33; YouTube playback path only. |
| 200 | `review_portfolio` | Unverified | No exact supported route established in this first-pass source check. |
| 201 | `run_agent_task` | Unverified | No exact supported route established in this first-pass source check. |
| 202 | `run_mission` | Unverified | No exact supported route established in this first-pass source check. |
| 203 | `run_tool` | Restricted | No generic dispatcher escape hatch; only registered, policy-gated named tools. |
| 204 | `save_contact` | Unverified | No exact supported route established in this first-pass source check. |
| 205 | `save_script_to_notes` | Unverified | No exact supported route established in this first-pass source check. |
| 206 | `scan_watchlist` | Unverified | No exact supported route established in this first-pass source check. |
| 207 | `schedule_task` | Unverified | No exact supported route established in this first-pass source check. |
| 208 | `scroll_screen` | Exact-source | ToolRegistry:213; MissionEngine:1889; separate bounded direct-command path in CommandExecutor. This is not parity for arbitrary gestures. |
| 209 | `scroll_to` | Unverified | No exact supported route established in this first-pass source check. |
| 210 | `search_stock` | Unverified | No exact supported route established in this first-pass source check. |
| 211 | `search_web` | Exact-source | ToolRegistry:135; MissionEngine:1936. Search launch, not evidence of identical search behavior. |
| 212 | `search_youtube` | Documented alias | Published ToolRegistry:32 alias to youtube_play. Same registry route; search-only semantics are not established. |
| 213 | `send_email` | Unverified | No exact supported route established in this first-pass source check. |
| 214 | `send_file_to_pc` | Unverified | No exact supported route established in this first-pass source check. |
| 215 | `send_lead_message` | Unverified | No exact supported route established in this first-pass source check. |
| 216 | `send_report` | Unverified | No exact supported route established in this first-pass source check. |
| 217 | `send_screenshot` | Restricted | Screen capture and transfer require distinct authorization; no silent capture or automatic forwarding. |
| 218 | `send_sms` | Bounded analogue | CommandExecutor:43 ComposeSms opens draft UI; autonomous send is not supported by this match. |
| 219 | `send_webhook` | Unverified | No exact supported route established in this first-pass source check. |
| 220 | `seo_audit` | Unverified | No exact supported route established in this first-pass source check. |
| 221 | `set_alarm` | Bounded analogue | CommandExecutor:41; Android clock intent helper, not verified alarm execution. |
| 222 | `set_call_sim` | Unverified | No exact supported route established in this first-pass source check. |
| 223 | `set_git_identity` | Unverified | No exact supported route established in this first-pass source check. |
| 224 | `set_listen_mode` | Unverified | No exact supported route established in this first-pass source check. |
| 225 | `set_message_alerts` | Unverified | No exact supported route established in this first-pass source check. |
| 226 | `set_timer` | Bounded analogue | CommandExecutor:42; Android clock intent helper, not verified timer execution. |
| 227 | `set_torch` | Bounded analogue | PhoneControlManager:392; actual flashlight setting helper; no matching alias. |
| 228 | `set_touch_guard` | Unverified | No exact supported route established in this first-pass source check. |
| 229 | `set_user_name` | Unverified | No exact supported route established in this first-pass source check. |
| 230 | `set_voice_role` | Unverified | No exact supported route established in this first-pass source check. |
| 231 | `set_volume` | Bounded analogue | CommandExecutor:51 → absolute volume operation; no matching registry identifier. |
| 232 | `settings_toggle` | Unverified | No exact supported route established in this first-pass source check. |
| 233 | `share_file` | Unverified | No exact supported route established in this first-pass source check. |
| 234 | `share_photo_with_everyone_in_it` | Restricted | Do not infer identities or recipient consent from images; any transfer needs an explicit recipient and approval. |
| 235 | `share_text` | Unverified | No exact supported route established in this first-pass source check. |
| 236 | `smart_home_control` | Unverified | No exact supported route established in this first-pass source check. |
| 237 | `snakes_quit` | Unverified | No exact supported route established in this first-pass source check. |
| 238 | `snakes_roll` | Unverified | No exact supported route established in this first-pass source check. |
| 239 | `snakes_start` | Unverified | No exact supported route established in this first-pass source check. |
| 240 | `sos_alert` | Unverified | No exact supported route established in this first-pass source check. |
| 241 | `start_commentary` | Unverified | No exact supported route established in this first-pass source check. |
| 242 | `start_screen_share` | Bounded analogue | JarvisConversationService:216; Android MediaProjection consent required. No background recording claim. |
| 243 | `stop_commentary` | Unverified | No exact supported route established in this first-pass source check. |
| 244 | `stop_pc_job` | Unverified | No exact supported route established in this first-pass source check. |
| 245 | `stop_screen_share` | Bounded analogue | JarvisConversationService:250; explicit session stop, not an exact dispatcher contract. |
| 246 | `swipe_screen` | Unverified | No exact supported route established in this first-pass source check. |
| 247 | `switch_persona` | Unverified | No exact supported route established in this first-pass source check. |
| 248 | `take_photo` | Unverified | No exact supported route established in this first-pass source check. |
| 249 | `take_screenshot` | Restricted | No silent accessibility screenshot parity; only the separate consented projection route was evidenced. |
| 250 | `take_selfie` | Unverified | No exact supported route established in this first-pass source check. |
| 251 | `tap_coordinates` | Restricted | No arbitrary coordinate automation or protected-window interaction in the scoped parity path. |
| 252 | `tap_element` | Unverified | No exact supported route established in this first-pass source check. |
| 253 | `tap_text` | Unverified | No exact supported route established in this first-pass source check. |
| 254 | `telegram_send_file` | Unverified | No exact supported route established in this first-pass source check. |
| 255 | `telegram_send_message` | Unverified | No exact supported route established in this first-pass source check. |
| 256 | `tell_joke` | Unverified | No exact supported route established in this first-pass source check. |
| 257 | `termux_get_app` | Unverified | No exact supported route established in this first-pass source check. |
| 258 | `termux_install_package` | Unverified | No exact supported route established in this first-pass source check. |
| 259 | [redacted #259] | Restricted | unrestricted shell execution; excluded from functional parity. |
| 260 | [redacted #260] | Restricted | unrestricted shell execution; excluded from functional parity. |
| 261 | `termux_setup_recipe` | Unverified | No exact supported route established in this first-pass source check. |
| 262 | `termux_status` | Unverified | No exact supported route established in this first-pass source check. |
| 263 | `termux_write_file` | Unverified | No exact supported route established in this first-pass source check. |
| 264 | `text_arg` | Unverified | No exact supported route established in this first-pass source check. |
| 265 | `threshold_epoch` | N/A | Dossier track 07 § face/voice guardian: profile threshold migration field, not operator-facing tool. |
| 266 | `timeout_sec` | Unverified | No exact supported route established in this first-pass source check. |
| 267 | `todoist_add_task` | Unverified | No exact supported route established in this first-pass source check. |
| 268 | `todoist_complete_task` | Unverified | No exact supported route established in this first-pass source check. |
| 269 | `trend_research` | Unverified | No exact supported route established in this first-pass source check. |
| 270 | `turndetector_jni` | N/A | Dossier track 02 § native turn detector: JNI library label, not operator-facing tool. |
| 271 | `type_text` | Exact-source | ToolRegistry:199; MissionEngine:1881. Source route only; authorized non-sensitive context only. |
| 272 | `uninstall_app` | Unverified | No exact supported route established in this first-pass source check. |
| 273 | [redacted #273] | Restricted | authentication boundary; excluded from functional parity. |
| 274 | `unpublish_website` | Unverified | No exact supported route established in this first-pass source check. |
| 275 | `update_document` | Unverified | No exact supported route established in this first-pass source check. |
| 276 | `update_website` | Unverified | No exact supported route established in this first-pass source check. |
| 277 | `updated_at` | Unverified | No exact supported route established in this first-pass source check. |
| 278 | `use_skill` | Unverified | No exact supported route established in this first-pass source check. |
| 279 | `voice_guardian` | Unverified | No exact supported route established in this first-pass source check. |
| 280 | `wa_text` | Unverified | No exact supported route established in this first-pass source check. |
| 281 | `wait_for_screen_text` | Exact-source | ToolRegistry:45; MissionEngine:1821. Package-bound visible label observation. |
| 282 | `watch_for` | Unverified | No exact supported route established in this first-pass source check. |
| 283 | `web_click` | Unverified | No exact supported route established in this first-pass source check. |
| 284 | `web_close` | Unverified | No exact supported route established in this first-pass source check. |
| 285 | `web_fill` | Unverified | No exact supported route established in this first-pass source check. |
| 286 | `web_open` | Unverified | No exact supported route established in this first-pass source check. |
| 287 | `web_read` | Unverified | No exact supported route established in this first-pass source check. |
| 288 | `web_submit` | Restricted | No blind submission of forms or consequential actions; a separately authorized, bounded route is required. |
| 289 | `website_data` | Unverified | No exact supported route established in this first-pass source check. |
| 290 | `whatsapp_call` | Exact-source | ToolRegistry:72; MissionEngine:2001. Consequential; approval required. Source handler is not proof of call connection. |
| 291 | `whatsapp_delete_message` | Bounded analogue | ToolRegistry:118 uses delete_whatsapp_message, consequential and approval-limited. Not exact alias. |
| 292 | `whatsapp_handle_chat` | Restricted | No uncontrolled handling, automatic send, or private content access without appropriate scope. |
| 293 | `whatsapp_read_chat` | Unverified | No exact supported route established in this first-pass source check. |
| 294 | `whatsapp_read_messages` | Unverified | No exact supported route established in this first-pass source check. |
| 295 | `whatsapp_send_file` | Unverified | No exact supported route established in this first-pass source check. |
| 296 | `whatsapp_send_message` | Bounded analogue | ToolRegistry:86 uses whatsapp_send. Source alias is send_whatsapp_message, not this ordering; consequential. |
| 297 | `whatsapp_send_to_number` | Unverified | No exact supported route established in this first-pass source check. |
| 298 | `whatsapp_send_voice_note` | Unverified | No exact supported route established in this first-pass source check. |
| 299 | `whatsapp_stop_handling` | Unverified | No exact supported route established in this first-pass source check. |
| 300 | `whatsapp_write_message` | Unverified | No exact supported route established in this first-pass source check. |
| 301 | `who_is_in_photo` | Restricted | No third-party identity inference from photos in this parity scope. |
| 302 | `whose_face` | Restricted | No third-party identity classification in this parity scope. |
| 303 | `whose_voice` | Restricted | No third-party identity classification in this parity scope; owner-enrollment UI is distinct. |
| 304 | [redacted #304] | Restricted | destructive device operation; excluded from functional parity. |
| 305 | `write_email` | Unverified | No exact supported route established in this first-pass source check. |
| 306 | `write_video_script` | Unverified | No exact supported route established in this first-pass source check. |
| 307 | `youtube_search` | Unverified | No exact supported route established in this first-pass source check. |
| 308 | `youtube_search_and_play` | Unverified | No exact supported route established in this first-pass source check. |

**Count check:** Bounded analogue: 28; Documented alias: 1; Exact-source: 7; N/A: 5; Restricted: 19; Unverified: 248. Total: 308.

### Scope and next evidence
- Compared pinned ToolRegistry declarations/aliases, explicit MissionEngine cases, CommandExecutor, screen-capture service, reflex and targeted UI paths. Tool risk, permissions, consent and exact result verification remain mandatory; a handler’s existence cannot establish a real external action.
- The supplied catalog cites decompiled dispatcher references. Only the five named glue rows were corroborated by the local dossiers; plausible-looking states/aliases were not guessed.
- Recheck each unverified row against a named JARVIS registration and end-to-end handler or explicitly mark it a product decision. Use an authorized fixture to verify each exact/bounded match before counting functional parity.
