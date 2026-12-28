SECTIONS {
  . = 0;
  .text : { *(.text.first) *(.text*) *(.rodata*) }
  imports = 0xC000;
  /DISCARD/ : { *(.note*) *(.comment*) *(.eh_frame*) }
}
