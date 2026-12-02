# Koris

Koris is a planned client-side shader-pack loader for Minecraft 1.12.2 on LiteLoader, with a shader selector in LiteOptimizer.

## Commands

- Verify the AI workflow setup: `python3 scripts/check-agent-setup.py`.
- Build with JDK 8: `./gradlew build`. Add `--offline` when dependencies are cached. The build runs `checkFinalPack` to verify source loading, ZIP parity, and include validation.
- Package a reproducible local candidate: `./gradlew reproducibleLitemod --offline -Pbuild_revision=106` under JDK 8. Freeze the numeric revision for each candidate; see `docs/BUILD.md` for matching LiteOptimizer packaging and the known dependency-source remapping workaround.
- Smoke-test the packaged artifact in Minecraft 1.12.2 with LiteLoader. Enter a world and check the client log for `Koris world render hook reached`. Repeat with LiteOptimizer 1.0.0 installed.

## Where to work

- `docs/README.md` describes the runtime design and compatibility target.
- `docs/local/PLAN.md` tracks implementation and client checks.
- `../LiteOptimizer` is the sibling integration checkout. The integration baseline is LiteOptimizer 1.0.0. Its Options → Video Settings entry opens `SodiumOptionsGUI` directly.

## Project constraints

- Target Minecraft 1.12.2, Java 8, and LiteLoader. Ship Koris as a separate client-side `.litemod`.
- LiteOptimizer must open Video Settings and render normally without Koris. A failed pack load must retain the previous working pipeline or recover to shaders off.
- LiteOptimizer already owns its terrain draw path. Inspect its mixins and terrain backend before adding shader hooks.

## Working agreement

- Inspect the relevant code and any existing changes before editing. Keep changes within the request.
- Before adding a code comment, ask whether it is necessary. If not, omit it. Keep necessary comments short and direct; explain only non-obvious constraints, never narrate edits, removed code, or what the code already says.
- Keep searches and command output scoped to the question. Summarize large findings and preserve the failure details needed to debug.
- Use the smallest useful check while iterating. Before finishing, run the relevant verification from above and report the exact command and result; explain any check that could not run.
- Update this file when a change makes one of its facts or commands false.
- Use `docs/local/PLAN.md` for work that needs a handoff across sessions or has multiple dependent steps. Keep its active task and acceptance criteria current when using it.
- When planning, write a complete, ordered task-by-task plan that an AI with limited project knowledge can execute without guessing. For each task, name the relevant files, dependencies, concrete actions, expected result, and verification. State constraints and unresolved decisions explicitly; update the plan as facts change.
- After a context reset or handoff, retain the task goal, files changed, decisions made, and checks still needed.
- Do not read or disclose secrets. Ask before destructive actions or external publication unless the user already authorized them.

## Documentation and local working files

- Write the project README using its supplied layout: centered introduction, relevant badges/demo, and practical user sections. Use `docs/local/AI_WORKFLOW.md` → Project README style for authoring guidance.

- Keep project documentation and durable context in `docs/`. Document important architecture, constraints, and decisions there even when summarized in this file; link to the relevant document.
- `docs/local/` contains local AI workflow and task notes. Read `docs/local/AI_WORKFLOW.md` when needed. Never stage, commit, force-add, or publish these files.
- Plans are local AI working material too. Keep every execution plan in `docs/local/`; never upload it to GitHub, include it in commits, or copy it into the README or public documentation.
- Keep AI workflow and operating instructions out of the project README and public documentation. Before committing, check staged paths for local working files.
