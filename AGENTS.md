# DBoard development rules

These instructions apply throughout this repository.

## Commits

- Use Conventional Commit style.
- Offer a patch and a matching commit message for each proposed commit.
  Save both files in `.ignored/` at the repository root.
- Check the working tree and index before giving commands. For edits already
  in the working tree, use `git apply --cached` to stage only the patch.
  Verify it first with `git apply --cached --check`. Use `git apply --index`
  only when the edits still need to be applied to both the files and index.
- Write the exact staging and `git commit -F` commands in chat using the
  paths in `.ignored/`. If the patch is already staged, skip the apply step.
  Keep unrelated staged changes out of the proposed commit.

## Documentation

- Keep every Markdown source line at or below 80 characters, including
  headings, lists, tables, code blocks and link definitions. Wrap prose at
  word boundaries. Use short relative links and split long examples.
- Write or update Markdown files under `docs/` as you work. Document changes
  to behavior, setup, architecture and recovery in the relevant guide.
  Record what you tested, the results and any limits on verification.
- Keep the root `README.md` short and useful to people trying the app.
  Update it sparingly when the introduction, quick start, essential warnings
  or links change. Put technical details and work history in `docs/`.

## Implementation

- Support Android only with Kotlin and C++ only, as much as you can.
- Never use Android AlertDialog. Prefer themed in-app screens and controls.
