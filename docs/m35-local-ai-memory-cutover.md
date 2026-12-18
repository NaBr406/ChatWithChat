# Ordinary Android direct mode: legacy AI cutover

Local Room conversations, normal title/message search, saved data, schema and
migrations remain in place. This is not a migration or upload. The old memory
preference is retained on disk but has no effect. Existing context checkpoints,
indices, and memory corpus are **not** cleared or rebuilt by the cutover.

- Direct provider assembly, including retry/continue rounds and scheduled
  generation, goes through the repository's raw, bounded recent turns. Keep the
  current input and normal provider instructions, not an omitted-history
  summary, old memory prompt, saved ranges/checkpoints, native compaction
  request, or scheduled fold. Attachments and normal same-chat images remain.
- Production DI binds no-storage memory and context adapters. Opening a legacy
  route does not instantiate its view model; old controls and the obsolete boot repair and scheduled retry receivers are not registered. Already-queued legacy worker classes resolve
  successfully without pulling old Hilt dependencies, processing or deleting
  historical files. Normal scheduled user chat work and MCP remain independent.
- The built-in tool catalog lacks local AI memory/proposal and cross-chat
  history tools. Plain user-driven history search still reads raw Room data.
  The old derived search schema/open compatibility callback stays intact.

Focused validation after Gradle is available (run serially in the merged
ordinary app, not against CloudLab):

    ./gradlew :app:testDebugUnitTest --tests '*ChatRepositoryImplTest.m35*'

The new tests invoke the ordinary repository provider assembly, including all
seven transport families and a repeated request with old/recent/current
sentinels. Existing historical suites were not deleted or marked ignored;
some assert pre-cutover memory injection and fold scheduling and are not
evidence of this new contract. No device or live provider is required for
these focussed tests. Full suite, phone, and upgrade data preservation require
separate replay; no live database was accessed by this change.
