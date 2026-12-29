/*
 * Lay the payload out as one flat image linked at address 0, with the DT_INIT
 * entry (aacl_init) as the very first byte so the injector can point DT_INIT at
 * blob_vaddr + 0. __blob_base marks that first byte for the PC-relative base
 * computation in payload.c.
 */
ENTRY(aacl_init)
SECTIONS
{
  . = 0;
  __blob_base = .;
  .text : {
    *(.text.cluster_init) /* independent entry first */
    *(.text.init)
    *(.text .text.*)
    *(.rodata .rodata.*)
  }
  /*
   * Writable data goes in its own PAGE-ALIGNED region so the injector can map
   * it in a second PT_LOAD with RW (not X) permission - the text segment is a
   * read-only file mapping that runtime mprotect cannot flip, so any global the
   * hooks must write (the reused log fd) has to live in a genuinely writable
   * segment. .data.rw is first and begins with the RW_MARK sentinel the
   * injector locates. Keep all writable globals initialised (PROGBITS, present
   * in the flat binary) so there is no .bss and filesz == memsz for this
   * region; flag it if a .bss appears anyway.
   */
  . = ALIGN(0x1000);
  __rw_start = .;
  .data.rw : { *(.data.rw) }
  .data    : { *(.data .data.*) }
  .bss     : { *(.bss .bss.*) *(COMMON) }
  __rw_end = .;
  ASSERT(__rw_end - __rw_start <= 4096, "Writable globals exceed injector page")
  /DISCARD/ : { *(.note.* .comment .eh_frame .eh_frame_hdr) }
}
