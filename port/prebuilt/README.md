# Programs that come ready built

`arm64-v8a/libps4convert.so` is ps4recomp, a program by CATONIX. It is an executable, not a library.
It has the name of a library because Android only unpacks such files and only starts programs from
that folder.

It is a separate work that is packed next to the launcher and the core, which are under the GPL. The
launcher or the core starts it as a process of its own, with a program to read and a file to write, and
reads the lines that it prints (`android/java/com/catonix/tekken7/NativeConverter.java` and
`src/core/fex/converted_code.cpp` in the patch for the core). It is not linked with
any part of shadPS4 and has none of its code. Its source is not in this repository, and it is not
under this repository's licence. All rights are with CATONIX.

It decrypts nothing: a protected or compressed program is refused.

`tests/converter/ps4convert-static` is the same program without Android's loader, so that the tests
can run it on a simulated processor.
