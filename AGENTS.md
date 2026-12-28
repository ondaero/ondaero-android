# Ondaero for Android: for AI agents

The Android app (Kotlin, Gradle).

**Tasks are in Ondaero.** Before any work read [docs/ai-collaboration.md](docs/ai-collaboration.md): take the task from
Ondaero, claim it, write the result back, and mark it done only when its acceptance criteria are met.

## Checks

```sh
./gradlew test lint assembleDebug
```

## Rules here

- Signing keys and local.properties never go into Git.
- Keep what works: reuse what is there, change only what the task is about, follow the code around it.
- What a person may see is decided by the hub, never by the app. Its protocol is `docs/protocol.md` of ondaero-hub.
- No tokens, codes or keys in Git, prompts, tasks or logs.
- Pushing, releasing and deploying need a person's yes.
