// QR codes, for the pages where the application draws them with ZXing (QrCode.java): the text as
// bytes, the lowest level of error correction, and the smallest version that has room for it.

const MARGIN = 4;

// For the versions 1 to 40: into how many blocks the bytes are split, and how many more of them
// each block gets, so that a reader can repair it.
const BLOCKS = [
  1, 1, 1, 1, 1, 2, 2, 2, 2, 4, 4, 4, 4, 4, 6, 6, 6, 6, 7, 8, 8, 9, 9, 10, 12, 12, 12, 13, 14, 15, 16, 17, 18, 19, 19,
  20, 21, 22, 24, 25,
];
const REPAIRS = [
  7, 10, 15, 20, 26, 18, 20, 24, 30, 18, 20, 24, 26, 30, 22, 24, 28, 30, 28, 28, 28, 28, 30, 30, 26, 28, 30, 30, 30, 30,
  30, 30, 30, 30, 30, 30, 30, 30, 30, 30,
];

const MASKS = [
  (x, y) => (x + y) % 2 === 0,
  (x, y) => y % 2 === 0,
  (x) => x % 3 === 0,
  (x, y) => (x + y) % 3 === 0,
  (x, y) => (Math.floor(y / 2) + Math.floor(x / 3)) % 2 === 0,
  (x, y) => ((x * y) % 2) + ((x * y) % 3) === 0,
  (x, y) => (((x * y) % 2) + ((x * y) % 3)) % 2 === 0,
  (x, y) => (((x + y) % 2) + ((x * y) % 3)) % 2 === 0,
];

const upTo = (count) => [...Array(count).keys()];

/* ----------------------------------------------------------------- the bytes */

// Bytes are multiplied by adding their logarithms, in the field with 256 elements.
const POWERS = [1];
upTo(254).forEach((i) => POWERS.push((POWERS[i] * 2) ^ (POWERS[i] > 127 ? 0x11d : 0)));
const LOGARITHMS = new Map(POWERS.map((power, exponent) => [power, exponent]));

function times(one, other) {
  return one && other ? POWERS[(LOGARITHMS.get(one) + LOGARITHMS.get(other)) % 255] : 0;
}

/** What is left of a block after a division, which is what a reader repairs it with. */
function repairsFor(block, count) {
  const divisor = upTo(count).reduce((product, i) => [...product, 0]
    .map((factor, place) => factor ^ times(product[place - 1], POWERS[i])), [1]);
  const rest = [...block, ...Array(count).fill(0)];
  block.forEach((_, start) => {
    const first = rest[start];
    divisor.forEach((factor, place) => {
      rest[start + place] ^= times(factor, first);
    });
  });
  return rest.slice(block.length);
}

/** Takes the first of each block, then the second of each, and so on. */
function inTurns(blocks) {
  return upTo(blocks.at(-1).length).flatMap((i) => blocks.filter((block) => i < block.length).map((block) => block[i]));
}

/** What bytes of data a version has room for, if so many squares are left for all of them. */
const roomFor = (version, squares) => Math.floor(squares / 8) - BLOCKS[version - 1] * REPAIRS[version - 1];

function allBytes(text, version, room) {
  const hex = (value, digits) => value.toString(16).padStart(digits, '0');
  // A four for "bytes follow", how many, the bytes themselves and a zero for the end
  const data = `4${hex(text.length, version < 10 ? 2 : 4)}${text.map((byte) => hex(byte, 2)).join('')}0`
    .match(/../g).map((pair) => parseInt(pair, 16));
  upTo(room - data.length).forEach((i) => data.push(i % 2 === 0 ? 0xec : 0x11));

  // The last blocks are longer if the data cannot be split evenly
  const count = BLOCKS[version - 1];
  const start = (block) => block * Math.floor(room / count) + Math.max(0, block - (count - (room % count)));
  const blocks = upTo(count).map((block) => data.slice(start(block), start(block + 1)));

  return [...inTurns(blocks), ...inTurns(blocks.map((block) => repairsFor(block, REPAIRS[version - 1])))];
}

/* --------------------------------------------------------------- the squares */

/** A number, and behind it the rest of its division, so that some of its bits may be unreadable. */
function repairable(value, divisor, length) {
  let rest = value << length;
  while (rest >> length) {
    rest ^= divisor << (Math.clz32(divisor) - Math.clz32(rest));
  }
  return (value << length) | rest;
}

/** Everything that is the same for each text. Squares for data are null. */
function frame(version) {
  const size = 17 + 4 * version;
  const last = size - 7;
  const squares = upTo(size).map((y) => upTo(size).map((x) => (x === 6 || y === 6 ? (x + y) % 2 === 0 : null)));

  /** Rings around a centre, dark but for some of them. */
  function rings(centerX, centerY, radius, light) {
    for (let y = Math.max(0, centerY - radius); y <= Math.min(size - 1, centerY + radius); y += 1) {
      for (let x = Math.max(0, centerX - radius); x <= Math.min(size - 1, centerX + radius); x += 1) {
        squares[y][x] = !light.includes(Math.max(Math.abs(x - centerX), Math.abs(y - centerY)));
      }
    }
  }

  // Small ones at even distances, but none where a large one is
  const more = version === 1 ? 0 : Math.floor(version / 7) + 1;
  const step = version === 32 ? 26 : 2 * Math.ceil((last - 6) / more / 2);
  const centers = [6, ...upTo(more).map((i) => last - (more - 1 - i) * step)];
  centers.forEach((y) => centers.forEach((x) => {
    if (Math.min(x, y) > 6 || (x !== y && Math.max(x, y) < last)) {
      rings(x, y, 2, [1]);
    }
  }));
  [[3, 3], [size - 4, 3], [3, size - 4]].forEach(([x, y]) => rings(x, y, 4, [2, 4]));

  if (version >= 7) {
    const bits = repairable(version, 0x1f25, 12);
    upTo(18).forEach((i) => {
      const [one, other] = [Math.floor(i / 3), size - 11 + (i % 3)];
      squares[one][other] = Boolean((bits >> i) & 1);
      squares[other][one] = Boolean((bits >> i) & 1);
    });
  }
  // Which mask is used. That is written twice, and until it is chosen it only needs its places.
  writeMask(squares, 0);
  return squares;
}

function writeMask(squares, mask) {
  const size = squares.length;
  const bits = repairable(8 | mask, 0x537, 10) ^ 0x5412;
  upTo(15).forEach((i) => {
    const dark = Boolean((bits >> i) & 1);
    // Past the dotted lines, which have the number six
    const along = i < 6 ? i : i + 1;
    if (i < 8) {
      squares[along][8] = dark;
      squares[8][size - 1 - i] = dark;
    } else {
      squares[8][i === 8 ? 7 : 14 - i] = dark;
      squares[size - 15 + i][8] = dark;
    }
  });
  squares[size - 8][8] = true;
}

/** The squares for data in the order of its bits: in columns of two from the right, up and down in turns. */
function places(squares) {
  const size = squares.length;
  const columns = upTo((size - 1) / 2).map((i) => size - 1 - 2 * i).map((right) => (right > 6 ? right : right - 1));
  return columns.flatMap((right, i) => upTo(size)
    .map((line) => (i % 2 === 0 ? size - 1 - line : line))
    .flatMap((y) => [[right, y], [right - 1, y]]))
    .filter(([x, y]) => squares[y][x] === null);
}

/** How hard it is to read: long lines, large areas, what looks like a corner, too dark or too light. */
function penalty(squares) {
  const size = squares.length;
  const turned = upTo(size).map((x) => squares.map((row) => row[x]));
  const lines = [...squares, ...turned].map((line) => line.map(Number).join(''));

  const long = lines.flatMap((line) => line.match(/0{5,}|1{5,}/g) ?? []).reduce((sum, run) => sum + run.length - 2, 0);
  const areas = squares.slice(1).reduce((sum, row, y) => sum
    + row.slice(1).filter((dark, x) => [row[x], squares[y][x], squares[y][x + 1]].every((other) => other === dark)).length, 0);
  const corners = lines.reduce((sum, line) => sum
    + [...line.matchAll(/(?=1011101)/g)].filter(({ index }) => line.slice(index + 7, index + 11) === '0000'
      || (index >= 4 && line.slice(index - 4, index) === '0000')).length, 0);
  const dark = squares.flat().filter(Boolean).length;
  const uneven = Math.floor((Math.abs(dark * 2 - size * size) * 10) / (size * size));

  return long + areas * 3 + corners * 40 + uneven * 10;
}

/** For an <svg>: the length of its sides with the margin, and its dark parts, one bar for each run in a row. */
export function qrCode(text) {
  const bytes = [...new TextEncoder().encode(text)];
  const version = BLOCKS.findIndex((_, i) => bytes.length + (i < 9 ? 2 : 3)
    <= roomFor(i + 1, frame(i + 1).flat().filter((square) => square === null).length)) + 1;
  const empty = frame(version);
  const free = places(empty);
  const bits = allBytes(bytes, version, roomFor(version, free.length))
    .flatMap((byte) => [7, 6, 5, 4, 3, 2, 1, 0].map((bit) => Boolean((byte >> bit) & 1)));

  const candidates = MASKS.map((isTurned, mask) => {
    const squares = empty.map((row) => [...row]);
    free.forEach(([x, y], i) => {
      squares[y][x] = (bits[i] ?? false) !== isTurned(x, y);
    });
    writeMask(squares, mask);
    return { squares, penalty: penalty(squares) };
  });
  const { squares } = candidates.reduce((best, other) => (other.penalty < best.penalty ? other : best));

  const path = squares.map((row, y) => [...row.map(Number).join('').matchAll(/1+/g)]
    .map(({ index, 0: run }) => `M${index + MARGIN} ${y + MARGIN}h${run.length}v1h-${run.length}z`).join('')).join('');
  return { size: squares.length + 2 * MARGIN, path };
}
