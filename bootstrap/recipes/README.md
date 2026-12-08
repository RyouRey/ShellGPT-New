# Resep paket tambahan ShellGPT

Paket yang tidak ada di termux-packages resmi. `prepare-termux-packages.sh` menyalin setiap
folder di sini ke `packages/<nama>/` sebelum build, jadi formatnya sama dengan resep Termux
(`build.sh`, `*.subpackage.sh`, `*.patch`).

| Paket | Sumber | Catatan |
|---|---|---|
| keystone | keystone-engine/keystone (commit terpatok) | library, `kstool`, subpaket `python-keystone` |
| python-lief | lief-project/LIEF 1.0.0 | modul Python `lief` (binding nanobind dibangun lewat CMake) |
| r2ghidra | radareorg/r2ghidra (versi = radare2) | decompiler Ghidra untuk radare2; spesifikasi Sleigh dikompilasi oleh `sleighc` versi host |
| rz-ghidra | rizinorg/rz-ghidra (versi = seri rizin) | decompiler Ghidra untuk rizin; sama seperti di atas |

Spesifikasi Sleigh hanya untuk prosesor yang relevan dengan Android dan aplikasi
(AARCH64, ARM, x86, Dalvik, JVM, MIPS, RISCV) supaya paket tetap kecil.
