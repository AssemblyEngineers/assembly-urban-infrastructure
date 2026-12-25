package urban_infrastructure;

import java.nio.ByteBuffer;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;

/// A cursor over the bytes of a solved file. It refuses, rather than fails, on any bytes that break
/// the format, since a lowerer's unchecked exception would stop the plan of the whole site.
///
/// The Engine lends a read-only buffer at position 0. Every read here is at an absolute offset, so
/// the buffer itself never moves.
final class Wire {
  static final int DIGEST_BYTES = 32;

  /// The largest integer of the format. `Integer` is outside the allow-list, and even a constant of
  /// it leaves its name in the class file.
  static final int MAX_WORD = 0x7fffffff;

  private static final int CHECKSUM_BYTES = 4;
  private static final int WORD_BYTES = 4;
  private static final int CRC_POLYNOMIAL = 0xedb88320;

  private final ByteBuffer bytes;

  /// The offset of the checksum, which is the end of what may be read.
  private final int end;

  private int cursor;

  /// Checks the size and then the checksum of everything before it, so that no field of a file that
  /// was cut short or merged is ever believed. Such a file is no solution at all, and the structure
  /// has to be solved again.
  Wire(ByteBuffer bytes, int largest) throws LoweringRefusal {
    this.bytes = bytes;
    int size = bytes.remaining();
    if (size > largest || size < CHECKSUM_BYTES) throw stale();

    end = size - CHECKSUM_BYTES;
    if (checksum(bytes, end) != wordAt(end)) throw stale();
  }

  /// The CRC-32 of the first `length` bytes, as `java.util.zip.CRC32` gives it, which a lowerer may
  /// not name.
  static int checksum(ByteBuffer bytes, int length) {
    var table = new int[256];
    for (int i = 0; i < table.length; i++) {
      int entry = i;
      for (int bit = 0; bit < 8; bit++) {
        entry = (entry >>> 1) ^ (CRC_POLYNOMIAL & -(entry & 1));
      }
      table[i] = entry;
    }

    int checksum = -1;
    for (int i = 0; i < length; i++) {
      checksum = (checksum >>> 8) ^ table[(checksum ^ bytes.get(i)) & 255];
    }
    return ~checksum;
  }

  /// The refusal that lets a solve run. The Engine runs no solver on a site where a lowerer refuses
  /// in words of its own, so a file that a solve would replace has to be refused with this one.
  static LoweringRefusal stale() {
    return new LoweringRefusal("stale_solution");
  }

  /// A refusal of a file that is whole and still breaks the format, which only a defect in a
  /// component gives. It keeps the site from being solved until the file is gone, so it says so.
  static LoweringRefusal damaged(String reason) {
    return new LoweringRefusal(
        "Saved solution is damaged: " + reason + ". Delete it and solve again.");
  }

  /// A refusal for what was read just now. Its text never quotes a token of the file, since a
  /// refusal has room for 200 characters and a token can have 255.
  LoweringRefusal broken(String reason) {
    return damaged(reason + " (before byte " + cursor + ")");
  }

  int octet(String what) throws LoweringRefusal {
    if (cursor >= end) throw truncated(what);
    return bytes.get(cursor++) & 255;
  }

  /// A signed integer of four bytes, the highest first.
  int word(String what) throws LoweringRefusal {
    if (end - cursor < WORD_BYTES) throw truncated(what);
    int value = wordAt(cursor);
    cursor += WORD_BYTES;
    return value;
  }

  /// An integer from `least` to `most`, both included.
  int word(String what, int least, int most) throws LoweringRefusal {
    int value = word(what);
    if (value < least || value > most) {
      throw broken("the " + what + " is " + value + ", which is not from " + least + " to " + most);
    }
    return value;
  }

  /// A byte from 0 to `most`.
  int choice(String what, int most) throws LoweringRefusal {
    int value = octet(what);
    if (value > most) {
      throw broken("the " + what + " is " + value + ", which is not from 0 to " + most);
    }
    return value;
  }

  /// The number of entries of a list, which is no more than the bytes left could hold. So a damaged
  /// count cannot make a reader ask for more memory than the file is large.
  int count(String what, int leastEntryBytes) throws LoweringRefusal {
    return count(what, leastEntryBytes, MAX_WORD);
  }

  /// The number of entries of a list that has a limit of its own.
  int count(String what, int leastEntryBytes, int most) throws LoweringRefusal {
    int room = (end - cursor - WORD_BYTES) / leastEntryBytes;
    return word("number of " + what, 0, room < most ? room : most);
  }

  /// Whether the next bytes are this digest. The cursor passes them either way.
  boolean digestIs(String what, ByteBuffer expected) throws LoweringRefusal {
    if (end - cursor < DIGEST_BYTES) throw truncated(what);

    boolean same = expected.remaining() == DIGEST_BYTES;
    for (int i = 0; i < DIGEST_BYTES; i++) {
      byte saved = bytes.get(cursor++);
      if (same && saved != expected.get(i)) same = false;
    }
    return same;
  }

  /// Passes a digest that nothing is compared with.
  void passDigest(String what) throws LoweringRefusal {
    if (end - cursor < DIGEST_BYTES) throw truncated(what);
    cursor += DIGEST_BYTES;
  }

  /// A text of 1 to 255 characters of the token alphabet, with its length in one byte before it.
  String token(String what) throws LoweringRefusal {
    int length = octet(what);
    if (length == 0) throw broken("the " + what + " is empty");
    if (length > end - cursor) throw truncated(what);

    String text = "";
    for (int i = 0; i < length; i++) {
      int character = octet(what);
      if (!inToken(character)) {
        throw broken("the " + what + " has a character it may not have");
      }
      text = text + (char) character;
    }
    return text;
  }

  /// A token that is also a name of the design language, which starts with a letter and holds only
  /// lowercase letters, digits and `_`.
  String name(String what) throws LoweringRefusal {
    int start = cursor + 1;
    String text = token(what);
    for (int i = start; i < cursor; i++) {
      int character = bytes.get(i);
      if (!inName(character) || i == start && !isLetter(character)) {
        throw broken("the " + what + " is not a name");
      }
    }
    return text;
  }

  /// Compares two tokens by the offsets of their length bytes. A lowerer may not compare strings by
  /// order, and byte order is code point order for these characters.
  boolean precedes(int left, int right) {
    int leftLength = bytes.get(left) & 255;
    int rightLength = bytes.get(right) & 255;
    for (int i = 1; i <= leftLength && i <= rightLength; i++) {
      byte a = bytes.get(left + i);
      byte b = bytes.get(right + i);
      if (a != b) return a < b;
    }
    return leftLength < rightLength;
  }

  int offset() {
    return cursor;
  }

  /// The number of bytes from the cursor to the checksum.
  int left() {
    return end - cursor;
  }

  /// The integer just before the checksum, which is read without moving the cursor.
  int last(String what) throws LoweringRefusal {
    if (end - cursor < WORD_BYTES) throw truncated(what);
    return wordAt(end - WORD_BYTES);
  }

  /// Passes over bytes that the reader has no use for.
  void skip(String what, int length) throws LoweringRefusal {
    if (length < 0 || length > end - cursor) throw truncated(what);
    cursor += length;
  }

  private int wordAt(int offset) {
    return (bytes.get(offset) << 24)
        | ((bytes.get(offset + 1) & 255) << 16)
        | ((bytes.get(offset + 2) & 255) << 8)
        | (bytes.get(offset + 3) & 255);
  }

  private LoweringRefusal truncated(String what) {
    return damaged("it ends inside the " + what + " at byte " + cursor);
  }

  private static boolean inToken(int character) {
    return inName(character)
        || character == ':'
        || character == '-'
        || character == '.'
        || character == '/';
  }

  private static boolean inName(int character) {
    return isLetter(character) || character >= '0' && character <= '9' || character == '_';
  }

  private static boolean isLetter(int character) {
    return character >= 'a' && character <= 'z';
  }
}
