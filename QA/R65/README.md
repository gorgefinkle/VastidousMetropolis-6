# R65 deferred-population regression

The Windows-specific directory-handle failure is reproduced by the queue's directory force path:
`FileChannel.open(shardDirectory, StandardOpenOption.READ)` can throw `AccessDeniedException` on Windows even though the job-file operation itself succeeded.

R65 treats that exception as an unsupported directory-fsync operation only when the path is an existing directory and `os.name` starts with `Windows`. All other access-denied errors still propagate.

The Java probe exercises the Windows classification, confirms file-path errors are not ignored, and verifies enqueue → poll → complete → recovery.
