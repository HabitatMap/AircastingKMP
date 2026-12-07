package pl.llp.aircasting.bluetooth.storage

import kotlin.collections.emptyList
import kotlin.test.Test
import kotlin.test.assertEquals

class LineAssemblerTest {
  private val assembler = LineAssembler()

  @Test
  fun returns_every_complete_line_of_a_chunk() {
    assertEquals(listOf("a,1", "b,2"), assembler.feed("a,1\nb,2\n"))
  }

  @Test
  fun joins_a_line_split_across_two_chunks() {
    assertEquals(emptyList(), assembler.feed("767,e2c2,01/06/20"))
    assertEquals(listOf("767,e2c2,01/06/2023,11:19:37"), assembler.feed("23,11:19:37\n"))
  }

  @Test
  fun keeps_the_unterminated_tail_for_the_next_chunk() {
    assertEquals(listOf("a,1"), assembler.feed("a,1\nb,"))
    assertEquals(listOf("b,2"), assembler.feed("2\n"))
  }

  @Test
  fun strips_carriage_returns_and_drops_blank_lines() {
    assertEquals(listOf("a,1", "b,2"), assembler.feed("a,1\r\n\r\nb,2\r\n"))
  }

  @Test
  fun flush_hands_out_the_unterminated_rest_once() {
    assembler.feed("a,1\nb,2")
    assertEquals(listOf("b,2"), assembler.flush())
    assertEquals(emptyList(), assembler.flush())
  }
}