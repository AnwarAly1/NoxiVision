"""Writes the wake word's keywords file from plain phrases (ARCHITECTURE.md §6.6).

sherpa-onnx's keyword spotter takes each keyword as the model's word pieces, one keyword per
line. Its own `text2token` tool needs Python packages; this script uses the standard library
only. It reads the pieces and their scores from the model's `bpe.model` (a SentencePiece
unigram model) and picks the highest-scoring split of each word.

Check: run it without phrases; it must reproduce the model's sample `keywords.txt` exactly.

    python3 tools/wakeword/encode_keywords.py <model dir>
    python3 tools/wakeword/encode_keywords.py <model dir> \\
        media/audio/src/main/assets/wakeword/keywords.txt "HEY CLAUDE" "HI CLAUDE" ...

The model dir is the unpacked
sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01.tar.bz2 (kws-models release). Each phrase is
tagged with itself ("HEY CLAUD" -> @HEY_CLAUD), so the app's log says which one was heard.
"""
import struct
import sys

def _varint(b, i):
    result = shift = 0
    while True:
        c = b[i]
        i += 1
        result |= (c & 0x7F) << shift
        shift += 7
        if c < 0x80:
            return result, i


def _fields(b):
    i = 0
    while i < len(b):
        key, i = _varint(b, i)
        number, wire = key >> 3, key & 7
        if wire == 0:
            value, i = _varint(b, i)
        elif wire == 1:
            value = b[i:i + 8]
            i += 8
        elif wire == 2:
            n, i = _varint(b, i)
            value = b[i:i + n]
            i += n
        elif wire == 5:
            value = b[i:i + 4]
            i += 4
        else:
            raise ValueError(f"wire type {wire}")
        yield number, wire, value


def load_pieces(path):
    """ModelProto.pieces: {piece: score} for NORMAL and USER_DEFINED pieces."""
    pieces = {}
    for number, wire, value in _fields(open(path, "rb").read()):
        if number != 1 or wire != 2:
            continue
        piece, score, kind = None, 0.0, 1
        for n2, _, v2 in _fields(value):
            if n2 == 1:
                piece = v2.decode()
            elif n2 == 2:
                score = struct.unpack("<f", v2)[0]
            elif n2 == 3:
                kind = v2
        if kind in (1, 4):
            pieces[piece] = score
    return pieces


def encode_word(word, pieces):
    """The split of '▁' + word into pieces with the highest total score (unigram Viterbi)."""
    text = "▁" + word
    n = len(text)
    longest = max(len(p) for p in pieces)
    best = [None] * (n + 1)
    best[0] = (0.0, 0)
    for end in range(1, n + 1):
        for start in range(max(0, end - longest), end):
            piece = text[start:end]
            if piece in pieces and best[start] is not None:
                score = best[start][0] + pieces[piece]
                if best[end] is None or score > best[end][0]:
                    best[end] = (score, start)
    if best[n] is None:
        raise ValueError(f"cannot encode {word!r}")
    out, end = [], n
    while end > 0:
        start = best[end][1]
        out.append(text[start:end])
        end = start
    return out[::-1]


def encode(phrase, pieces):
    return " ".join(piece for word in phrase.upper().split() for piece in encode_word(word, pieces))


def main(argv):
    if len(argv) < 2:
        sys.exit(__doc__)
    model_dir = argv[1]
    pieces = load_pieces(f"{model_dir}/bpe.model")
    raw = [line.strip() for line in open(f"{model_dir}/keywords_raw.txt") if line.strip()]
    expected = [line.strip() for line in open(f"{model_dir}/keywords.txt") if line.strip()]
    wrong = [(r, encode(r, pieces), e) for r, e in zip(raw, expected) if encode(r, pieces) != e]
    for phrase, got, want in wrong:
        print(f"MISMATCH {phrase}: got {got!r}, want {want!r}", file=sys.stderr)
    if wrong:
        sys.exit("the encoder does not match the model's own keywords; not writing anything")
    print(f"{len(expected)}/{len(expected)} sample keywords reproduced", file=sys.stderr)
    if len(argv) < 4:
        return
    lines = [f"{encode(phrase, pieces)} @{'_'.join(phrase.upper().split())}" for phrase in argv[3:]]
    with open(argv[2], "w", encoding="utf-8") as out:
        out.write("\n".join(lines) + "\n")
    for phrase, line in zip(argv[3:], lines):
        print(f"{phrase}: {line}", file=sys.stderr)


if __name__ == "__main__":
    main(sys.argv)
