---
name: tdlib-telegram
description: TDLib/Telegram storage for Smriti. Use for login, upload/download, channels, FLOOD_WAIT, session safety.
---
# TDLib Telegram (Smriti)
- Identity split: main account owns channels, expendable uploader posts only. Test/throwaway account for spikes first.
- Own api_id/api_hash, never committed. Pace uploads, obey FLOOD_WAIT, resume/retry with backoff.
- Original file + display copy; SHA-256 manifest is source of truth, verify bytes after upload/download.
- Never send personal photos/data to helper AIs.
