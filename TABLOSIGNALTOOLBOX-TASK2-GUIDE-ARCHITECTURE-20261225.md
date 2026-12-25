# TabloSignalToolbox Task 2 — Universal Tablo Program Guide Architecture

**Report Date:** 2026-12-25
**Canonical Project:** /home/mike/Git/TabloSignalToolbox
**GitHub Repository:** mike111769/TabloSignalToolbox
**Branch:** main
**Commit:** 7432133d61505460ef732b811dc9863041b906ef
**Applies To:** TabloSignalToolbox, TabloStreamPlayer, TabloMpeg2HwTest, TabloStreamPlayer-AlphaTest, and all future Tablo applications

---

## Task 2: Universal Tablo Program Guide Architecture Requirement

### Overview

This is a permanent architecture requirement applying to ALL Tablo-related projects. It defines how guide data should be retrieved, cached, and shared across Tablo applications.

### Required Architecture

| # | Requirement | Description |
|---|-------------|-------------|
| 1 | Local-first guide retrieval | Retrieve program guide data directly from the Tablo device over the local network whenever its local API supports it |
| 2 | Persistent local cache | Store retrieved guide data persistently on the ONN device |
| 3 | Cache refresh | Refresh the cache when updated guide information becomes available |
| 4 | Offline resilience | Continue displaying cached guide information when the Tablo or Internet connection is temporarily unavailable |
| 5 | Non-blocking startup | Avoid blocking application startup while attempting a guide refresh |
| 6 | Cache timestamps | Track cache timestamps and implement sensible refresh and expiration behavior |
| 7 | No per-app external dependency | Do not depend on each application independently retrieving guide information from an external online guide provider |
| 8 | Shared reusable implementation | Prefer a reusable guide-data/cache implementation that can be shared across Tablo applications where practical |
