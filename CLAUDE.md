# Lotwise

A paper-trading Android app on a simulated exchange. It is a public portfolio project, so the code, the tests and the git history are all part of the product.

## Source of truth

- `SPEC.md`: what to build. Its §2 **Decisions** table settles the choices. Apply them, don't ask.
- `PLAN.md`: the slices, their order, and the "Done when" test of each.
- `NOTES.md`: blocked slices and run summaries. Create it when first needed.

## Two roles

**Main session** = the lead. It picks slices, starts one subagent per slice, checks the result, merges, and ticks the plan. It does not write feature code.

**Slice agent** = one fresh subagent for one slice. It writes the tests and the code in its own git worktree (a second checkout of the same repo). It never merges, never edits `PLAN.md`, `SPEC.md` or this file, and never starts another slice.

If you were started with a brief that names one slice, you are a slice agent. Go to "Slice agent: red, green, refactor".

## Main session: the loop

1. Read `PLAN.md`. A slice is **ready** when it is unticked and every item after its "After:" is ticked. Skip `[human]` items. Skip a `[device]` slice while `$ANDROID_HOME/platform-tools/adb devices` lists no device.
2. Take the ready slice with the lowest number. Take a second one only if its "Owns:" names different folders. Never run more than 2 at once: each one runs its own Gradle build. On a computer with less than 16 GB of memory (`sysctl -n hw.memsize`), run only 1.
3. Create the worktree: `git worktree add ../lotwise-wt/S07 -b s07 main`.
4. Start one subagent per slice with the brief below. Start two slices in the same message. Use the default model.
5. When the agent reports, check it yourself. Do not rely on its summary:
   - `git log --oneline main..s07` shows a `red:` commit before the `green:` commit.
   - `git show --stat <red>` lists only tests, fakes, test data and stubs that throw `TODO()`.
   - `git diff <last red> s07 -- '*/src/test/*'` is empty, except for recorded screenshots.
   - The diff matches the "Done when" text and the SPEC sections that the slice names.
   - For a UI slice, open the recorded screenshots and look at them.
6. For a slice tagged `[money]`, start one more fresh agent as reviewer. Give it the diff, the SPEC sections and no opinion of yours. Ask for wrong amounts, missing cases and races only.
7. If something is wrong, send it to the **same** slice agent with the evidence. After two failed rounds, use the stop rule.
8. Merge: `git merge --no-ff s07 -m "S07: <what now works>"`. Run the gate on `main`. Tick the box in `PLAN.md` and amend it into the merge commit.
9. Remove the worktree and the branch, then go back to step 1.
10. When no ready slice is left, add `## Run summary <date>` to `NOTES.md` and stop.

### Unattended run

The human is away. Nobody answers a question, so never ask one and never wait for one.

- **Start or restart**: run `git status` and `git worktree list` first. If an unticked slice already has a worktree, give it to a new slice agent that continues from its last commit.
- **A stop rule applies**: write the `NOTES.md` entry, commit it on `main`, keep the worktree, and go on with slices that do not depend on the blocked one. Do not guess a rule that SPEC.md leaves open.
- **`main` stays green**: if the gate fails on `main` after a merge, undo that merge before anything else and treat it as a failed round.
- **Slow commands**: run the gate with a 10-minute timeout or in the background. A timeout is not a test failure and not a pass.
- **The end**: when only `[human]`, `[device]` or blocked slices are left, write the run summary and stop.

### Brief for a slice agent

```
You are the slice agent for <Sxx: title> of Lotwise.
Worktree: <absolute path>. Branch: <sxx>. Work only there.
Read CLAUDE.md, the <Sxx> entry in PLAN.md, and SPEC.md <sections>.
You own: <folders>. Do not edit files outside them.
Already merged and ready to use: <types and functions, with file paths>.
Test first: <the "Test first" text from the plan>.
Done when: <the "Done when" text from the plan>.
Follow "Slice agent: red, green, refactor" and finish with the report format.
```

## Slice agent: red, green, refactor

1. **Red.** Write the tests from "Test first". Add only the stubs they need to compile, with `TODO()` as the body. Run them. Each one must fail because the behaviour is missing, not because of a typo or a setup error. Commit: `S07 red: <what the tests demand>`.
2. **Green.** Write the least code that makes them pass. Do not touch the tests. Commit: `S07 green: <what now works>`.
3. **Refactor.** Clean up with every test green. Commit as `S07 refactor: <what>`, or skip it when there is nothing to clean.
4. **A test turns out wrong, or a case is missing?** Go back to red: change the test in a new `S07 red:` commit whose message says why. Never change a test inside a green or refactor commit.
5. **Gate.** Run it in full. It must pass.
6. **Report**, in this format:
   - Commits: hash and message of each.
   - Red proof: test names and the failure line of each.
   - Gate: the last lines of the output.
   - Files changed outside the owned folders (should be none).
   - Anything in SPEC.md that was unclear, and what you assumed.

Keep a slice at about 300 changed lines, not counting screenshots. If it will be much larger, stop and report how to split it.

## Tests

- Take expected numbers from SPEC.md or work them out by hand. Never copy them from the program's output.
- Test through the public function, repository or screen. Do not test private code or how often something is called.
- Fakes only, no mocking library. Fakes that two modules need live in the owning module's `testFixtures`.
- No real time: use `runTest`, a fixed clock and a fixed seed. `Thread.sleep` and real `delay` are banned in tests.
- Room tests use a real in-memory database on Robolectric.
- Compose tests find elements by text, role or label. Use a test tag only when nothing else identifies the element.
- A new or changed screenshot is recorded with `recordRoborazziDebug`. Look at the image before you commit it.
- Never delete, skip or loosen a test to get green.

## Code rules

- No `Double` or `Float` for money, prices, lots or percentages (D-07). Division of money names its rounding.
- Composables take state and callbacks. Only the screen-level composable knows the ViewModel.
- A ViewModel exposes one `StateFlow` of one immutable UI state, built with `stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), …)`. No one-time event channels: a message is part of the state until the user has seen it.
- Lists in UI state are `ImmutableList`. Every `LazyColumn` item has a stable `key`.
- Collect with `collectAsStateWithLifecycle()`.
- Dispatchers, `Clock` and the seed are constructor parameters. No `GlobalScope`, no `runBlocking` outside tests.
- `catch` names the exact exception. Never swallow `CancellationException`.
- User-visible text is in `strings.xml`. Colours and spacing come from the theme in `:core:ui`.
- Comments explain why, not what.

## Hard rules

- **Clean room (D-01).** Never open, search or copy from another trading app's code on this computer. If you recognise something from an employer's product, leave it out.
- **No new dependency.** The version catalog is complete after S01. Anything else is a stop.
- **No network** in the app or in test code. Only Gradle and Robolectric may download, and only what the catalog names.
- Never commit keystores, `local.properties` or anything with a password.
- Never push. The human publishes the repo.

## Stop rules

Stop the slice, add an entry to `NOTES.md`, and tell the human when:

- the same test still fails after 3 real attempts;
- SPEC.md contradicts itself, or says nothing about something that changes behaviour;
- the slice needs a new dependency, a real secret, or a change outside its own folders;
- two review rounds did not fix the same problem.

Entry: `## Sxx <date>`, then **Tried**, **Failure** (exact error), **Needs** (the decision). Slices that do not depend on the blocked one may continue.

## Commands

```bash
# Gate: run before every merge
./gradlew spotlessCheck lintDebug :build-logic:test :core:model:test :core:exchange:test testDebugUnitTest :feature:portfolio:testReleaseUnitTest verifyRoborazziDebug

./gradlew :core:model:test --tests '*PriceStepTest'      # one test class
./gradlew spotlessApply                                  # format
./gradlew :feature:market:recordRoborazziDebug           # record screenshots of one module
./gradlew installDebug                                   # install on an emulator or phone
./gradlew :app:generateBaselineProfile                   # needs a device
./gradlew :benchmark:connectedBenchmarkAndroidTest       # needs a real phone
```

Set `ANDROID_HOME` and `JAVA_HOME` in the shell. A new worktree has no `local.properties`.

## Layout

SPEC §8 has the module list and the allowed dependencies. A feature that needs another feature gets a callback, and `:app` connects them.
