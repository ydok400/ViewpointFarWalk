Compile-only signature stubs. The game jar and Viewpoint.jar are Java 25 class files,
which the local javac 21 can't read, so we compile against these and ship only
the vpfarwalk classes. Each signature was copied from `javap` on the real classes
(PZ 42.22 / Viewpoint 0.1.7; re-checked 2026-12-17 against
PZ 42.23.0 / Viewpoint 0.1.7.2, all match). If either updates, re-check them.
