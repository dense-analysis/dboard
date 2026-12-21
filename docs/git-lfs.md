# Binary assets

Install Git LFS before cloning. Run `git lfs install --local` and
`git lfs pull` in an existing checkout before building. The Gradle
wrapper JAR, dictionaries, audio fixture and screenshots need LFS.

For a source-only checkout, use `GIT_LFS_SKIP_SMUDGE=1 git clone URL`.
Run `git lfs pull` before building or making a source archive.

Check new binary extensions with `git check-attr filter -- PATH`.
If the result is unspecified, add a rule to .gitattributes before
staging the file. Verify with `git lfs ls-files` and `git lfs fsck`.
