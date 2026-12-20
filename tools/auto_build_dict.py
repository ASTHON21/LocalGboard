# File: tools/auto_build_dict.py
#!/usr/bin/env python3
"""Offline dictionary builder for LocalGboard IME.

Automatically downloads open-source Rime (rime-ice) and OpenCC dictionaries from
GitHub using only Python 3 standard library modules, cleans and indexes them,
generates baseline bigrams, and outputs an optimized SQLite database ready for
Android assets (`app/src/main/assets/ime_dict.db`).
"""

from __future__ import annotations

import argparse
from dataclasses import dataclass
from pathlib import Path
import re
import sqlite3
import ssl
import sys
import time
import urllib.error
import urllib.request


@dataclass(frozen=True)
class DictSource:
    key: str
    filename: str
    url: str
    description: str
    optional_ext: bool = False


RIME_BASE_SOURCES: tuple[DictSource, ...] = (
    DictSource(
        key="rime_8105",
        filename="8105.dict.yaml",
        url="https://raw.githubusercontent.com/iDvel/rime-ice/main/cn_dicts/8105.dict.yaml",
        description="雾凇拼音 8105 常用单字表",
    ),
    DictSource(
        key="rime_base",
        filename="base.dict.yaml",
        url="https://raw.githubusercontent.com/iDvel/rime-ice/main/cn_dicts/base.dict.yaml",
        description="雾凇拼音核心基础词库",
    ),
    DictSource(
        key="rime_ext",
        filename="ext.dict.yaml",
        url="https://raw.githubusercontent.com/iDvel/rime-ice/main/cn_dicts/ext.dict.yaml",
        description="雾凇拼音扩展词库",
        optional_ext=True,
    ),
)

OPENCC_SOURCES: tuple[DictSource, ...] = (
    DictSource(
        key="opencc_st_chars",
        filename="STCharacters.txt",
        url="https://raw.githubusercontent.com/BYVoid/OpenCC/master/data/dictionary/STCharacters.txt",
        description="OpenCC 简繁单字表",
    ),
    DictSource(
        key="opencc_st_phrases",
        filename="STPhrases.txt",
        url="https://raw.githubusercontent.com/BYVoid/OpenCC/master/data/dictionary/STPhrases.txt",
        description="OpenCC 简繁词组表",
    ),
)

HAN_ONLY_RE = re.compile(r"^[\u3400-\u4dbf\u4e00-\u9fff]{1,8}$")
SYLLABLE_RE = re.compile(r"^[a-z]+$")
MAX_RETRIES = 3
DEFAULT_FREQ = 100
BIGRAM_MIN_FREQ = 500
BIGRAM_MIN_LEN = 4
DOWNLOAD_TIMEOUT_SEC = 45
DOWNLOAD_CHUNK_SIZE = 64 * 1024
USER_AGENT = "LocalGboard-DictBuilder/1.0 (+https://github.com/iDvel/rime-ice)"


def resolve_project_root() -> Path:
    return Path(__file__).resolve().parent.parent


def build_download_url(raw_url: str, mirror: str) -> str:
    prefix = mirror.strip()
    if not prefix:
        return raw_url
    return f"{prefix.rstrip('/')}/{raw_url}"


def create_ssl_context(insecure: bool) -> ssl.SSLContext:
    if insecure:
        return ssl._create_unverified_context()
    return ssl.create_default_context()


def format_size(num_bytes: int) -> str:
    if num_bytes < 1024:
        return f"{num_bytes} B"
    if num_bytes < 1024 * 1024:
        return f"{num_bytes / 1024:.1f} KB"
    return f"{num_bytes / (1024 * 1024):.2f} MB"


def download_file(
    source: DictSource,
    cache_dir: Path,
    mirror: str,
    force_download: bool,
    ssl_context: ssl.SSLContext,
) -> Path:
    cache_dir.mkdir(parents=True, exist_ok=True)
    target_path = cache_dir / source.filename

    if target_path.exists() and target_path.stat().st_size > 0 and not force_download:
        print(
            f"[SKIP] {source.description} ({source.filename}) 已缓存: "
            f"{format_size(target_path.stat().st_size)}"
        )
        return target_path

    download_url = build_download_url(source.url, mirror)
    temp_path = target_path.with_suffix(target_path.suffix + ".part")

    last_error: Exception | None = None
    for attempt in range(1, MAX_RETRIES + 1):
        try:
            print(
                f"[DOWN] ({attempt}/{MAX_RETRIES}) {source.description}: {download_url}",
                flush=True,
            )
            request = urllib.request.Request(
                download_url,
                headers={"User-Agent": USER_AGENT},
            )
            with urllib.request.urlopen(
                request,
                timeout=DOWNLOAD_TIMEOUT_SEC,
                context=ssl_context,
            ) as response:
                content_length_header = response.headers.get("Content-Length")
                total_size = int(content_length_header) if content_length_header and content_length_header.isdigit() else 0
                downloaded = 0
                last_reported_pct = -10

                with temp_path.open("wb") as out_file:
                    while True:
                        chunk = response.read(DOWNLOAD_CHUNK_SIZE)
                        if not chunk:
                            break
                        out_file.write(chunk)
                        downloaded += len(chunk)

                        if total_size > 0:
                            pct = int(downloaded * 100 / total_size)
                            if pct - last_reported_pct >= 20 or pct == 100:
                                last_reported_pct = pct
                                print(
                                    f"       进度: {pct:3d}% ({format_size(downloaded)} / {format_size(total_size)})",
                                    flush=True,
                                )

            if not temp_path.exists() or temp_path.stat().st_size == 0:
                raise IOError("下载内容为空")

            temp_path.replace(target_path)
            print(
                f"[ OK ] {source.filename} 下载完成: {format_size(target_path.stat().st_size)}"
            )
            return target_path
        except (urllib.error.URLError, urllib.error.HTTPError, TimeoutError, OSError) as exc:
            last_error = exc
            if temp_path.exists():
                try:
                    temp_path.unlink()
                except OSError:
                    pass
            print(f"[WARN] {source.filename} 第 {attempt} 次下载失败: {exc}")
            if attempt < MAX_RETRIES:
                wait_sec = attempt * 1.5
                time.sleep(wait_sec)

    raise RuntimeError(
        f"无法下载 {source.filename}（已重试 {MAX_RETRIES} 次）: {last_error}"
    )


def normalize_syllable(raw: str) -> str:
    s = raw.strip().lower()
    s = s.replace("ü", "v").replace("u:", "v").replace("'", "")
    return s


def parse_freq(raw_freq: str) -> int:
    token = raw_freq.strip()
    if not token:
        return DEFAULT_FREQ
    # Strip optional inline comment or trailing percentage weight
    token = token.split("#", 1)[0].strip()
    if token.endswith("%"):
        token = token[:-1].strip()
    try:
        value = int(round(float(token)))
        return value if value >= 0 else DEFAULT_FREQ
    except ValueError:
        return DEFAULT_FREQ


def parse_rime_dict(
    yaml_paths: list[Path],
) -> dict[tuple[str, str], tuple[str, str, int]]:
    """Parse Rime .dict.yaml files into {(word, pinyin): (pinyin_key, abbr, max_freq)}."""
    lexicon: dict[tuple[str, str], tuple[str, str, int]] = {}
    total_raw_rows = 0
    total_skipped_rows = 0

    for path in yaml_paths:
        print(f"[PARSE] 读取词库: {path.name} ...", flush=True)
        in_body = False
        file_kept = 0
        file_skipped = 0

        with path.open("r", encoding="utf-8") as fh:
            for raw_line in fh:
                line = raw_line.strip()
                if not in_body:
                    if line == "...":
                        in_body = True
                    continue

                if not line or line.startswith("#"):
                    continue

                total_raw_rows += 1
                parts = raw_line.rstrip("\r\n").split("\t")
                if len(parts) < 2:
                    file_skipped += 1
                    continue

                word = parts[0].strip()
                if not HAN_ONLY_RE.match(word):
                    file_skipped += 1
                    continue

                raw_pinyin = parts[1].split("#", 1)[0].strip()
                if not raw_pinyin:
                    file_skipped += 1
                    continue

                syllables = [normalize_syllable(tok) for tok in raw_pinyin.split() if tok.strip()]
                if not syllables or any(not SYLLABLE_RE.match(syl) for syl in syllables):
                    file_skipped += 1
                    continue

                pinyin = " ".join(syllables)
                pinyin_key = "".join(syllables)
                abbr = "".join(syl[0] for syl in syllables)
                freq = parse_freq(parts[2]) if len(parts) >= 3 else DEFAULT_FREQ

                key = (word, pinyin)
                existing = lexicon.get(key)
                if existing is None or freq > existing[2]:
                    lexicon[key] = (pinyin_key, abbr, freq)
                file_kept += 1

        total_skipped_rows += file_skipped
        print(
            f"        {path.name}: 有效行 {file_kept:,}，过滤 {file_skipped:,}，"
            f"当前去重词条总数 {len(lexicon):,}"
        )

    print(
        f"[INFO] 词库合并完成: 原始 {total_raw_rows:,} 行，"
        f"过滤 {total_skipped_rows:,} 行，最终去重 {len(lexicon):,} 条。"
    )
    return lexicon


def build_bigrams(
    lexicon: dict[tuple[str, str], tuple[str, str, int]],
) -> dict[tuple[str, str], int]:
    """Generate baseline prev->next bigrams from high-frequency 4+ Han-char words."""
    bigrams: dict[tuple[str, str], int] = {}
    for (word, _pinyin), (_pinyin_key, _abbr, freq) in lexicon.items():
        if freq < BIGRAM_MIN_FREQ or len(word) < BIGRAM_MIN_LEN:
            continue
        prev_part = word[:2]
        next_part = word[2:]
        pair = (prev_part, next_part)
        existing = bigrams.get(pair, 0)
        if freq > existing:
            bigrams[pair] = freq
    print(f"[INFO] Bigram 联想词构建完成: {len(bigrams):,} 对（阈值 freq >= {BIGRAM_MIN_FREQ}）。")
    return bigrams


def parse_opencc_s2t(paths: list[Path]) -> dict[str, str]:
    mapping: dict[str, str] = {}
    for path in paths:
        print(f"[PARSE] 读取简繁表: {path.name} ...", flush=True)
        count = 0
        with path.open("r", encoding="utf-8") as fh:
            for raw_line in fh:
                line = raw_line.strip()
                if not line or line.startswith("#"):
                    continue
                parts = line.split("\t")
                if len(parts) < 2:
                    continue
                simp = parts[0].strip()
                candidates = parts[1].strip().split()
                if not simp or not candidates:
                    continue
                trad = candidates[0].strip()
                if trad:
                    mapping[simp] = trad
                    count += 1
        print(f"        {path.name}: 读取 {count:,} 条映射。")
    print(f"[INFO] OpenCC 简繁映射总计: {len(mapping):,} 条。")
    return mapping


def write_sqlite_database(
    output_path: Path,
    lexicon: dict[tuple[str, str], tuple[str, str, int]],
    bigrams: dict[tuple[str, str], int],
    opencc_map: dict[str, str],
) -> dict[str, int]:
    output_path.parent.mkdir(parents=True, exist_ok=True)
    temp_db_path = output_path.with_suffix(output_path.suffix + ".tmp")
    if temp_db_path.exists():
        temp_db_path.unlink()

    print(f"[DB  ] 正在构建 SQLite 数据库: {output_path} ...", flush=True)
    conn = sqlite3.connect(str(temp_db_path))
    try:
        cur = conn.cursor()
        cur.execute("PRAGMA page_size = 4096;")
        cur.execute("PRAGMA journal_mode = MEMORY;")
        cur.execute("PRAGMA synchronous = OFF;")
        cur.execute("PRAGMA temp_store = MEMORY;")

        cur.executescript(
            """
            CREATE TABLE lexicon (
                id INTEGER PRIMARY KEY,
                word TEXT NOT NULL,
                pinyin TEXT NOT NULL,
                pinyin_key TEXT NOT NULL,
                abbr TEXT NOT NULL,
                freq INTEGER NOT NULL
            );

            CREATE TABLE bigram (
                id INTEGER PRIMARY KEY,
                prev TEXT NOT NULL,
                next TEXT NOT NULL,
                freq INTEGER NOT NULL
            );

            CREATE TABLE user_dict (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                word TEXT NOT NULL,
                pinyin TEXT NOT NULL,
                pinyin_key TEXT NOT NULL,
                abbr TEXT NOT NULL,
                freq INTEGER NOT NULL DEFAULT 1,
                last_used INTEGER NOT NULL DEFAULT 0,
                UNIQUE(word, pinyin)
            );

            CREATE TABLE opencc_s2t (
                simp TEXT PRIMARY KEY,
                trad TEXT NOT NULL
            ) WITHOUT ROWID;
            """
        )

        # Sort lexicon by (pinyin_key, freq DESC) for better B-tree locality on Android
        lexicon_rows = sorted(
            (
                (word, pinyin, pinyin_key, abbr, freq)
                for (word, pinyin), (pinyin_key, abbr, freq) in lexicon.items()
            ),
            key=lambda item: (item[2], -item[4], item[0]),
        )
        cur.execute("BEGIN;")
        cur.executemany(
            "INSERT INTO lexicon (word, pinyin, pinyin_key, abbr, freq) VALUES (?, ?, ?, ?, ?);",
            lexicon_rows,
        )

        bigram_rows = sorted(
            ((prev, next_w, freq) for (prev, next_w), freq in bigrams.items()),
            key=lambda item: (item[0], -item[2], item[1]),
        )
        cur.executemany(
            "INSERT INTO bigram (prev, next, freq) VALUES (?, ?, ?);",
            bigram_rows,
        )

        opencc_rows = sorted(opencc_map.items(), key=lambda item: item[0])
        cur.executemany(
            "INSERT OR REPLACE INTO opencc_s2t (simp, trad) VALUES (?, ?);",
            opencc_rows,
        )
        cur.execute("COMMIT;")

        print("[DB  ] 正在创建索引并压缩体积 ...", flush=True)
        cur.executescript(
            """
            CREATE INDEX idx_lexicon_pinyin_key_freq ON lexicon(pinyin_key, freq DESC);
            CREATE INDEX idx_lexicon_abbr_freq ON lexicon(abbr, freq DESC);
            CREATE INDEX idx_lexicon_pinyin ON lexicon(pinyin);
            CREATE INDEX idx_bigram_prev_freq ON bigram(prev, freq DESC);
            CREATE INDEX idx_user_dict_pinyin_key_freq ON user_dict(pinyin_key, freq DESC);
            CREATE INDEX idx_user_dict_abbr_freq ON user_dict(abbr, freq DESC);
            """
        )

        counts = {
            "lexicon": cur.execute("SELECT COUNT(*) FROM lexicon;").fetchone()[0],
            "bigram": cur.execute("SELECT COUNT(*) FROM bigram;").fetchone()[0],
            "user_dict": cur.execute("SELECT COUNT(*) FROM user_dict;").fetchone()[0],
            "opencc_s2t": cur.execute("SELECT COUNT(*) FROM opencc_s2t;").fetchone()[0],
        }

        cur.execute("ANALYZE;")
        cur.execute("PRAGMA journal_mode = DELETE;")
        conn.commit()
        cur.execute("VACUUM;")
        cur.execute("PRAGMA synchronous = FULL;")
        conn.commit()
    except Exception:
        conn.close()
        if temp_db_path.exists():
            temp_db_path.unlink()
        raise
    else:
        conn.close()

    temp_db_path.replace(output_path)
    return counts


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    root = resolve_project_root()
    parser = argparse.ArgumentParser(
        description="从 GitHub 自动拉取开源中文词库并构建 LocalGboard 离线 SQLite 词库。",
    )
    parser.add_argument(
        "--include-ext",
        action="store_true",
        help="额外下载并合并雾凇拼音扩展词库 (ext.dict.yaml)。",
    )
    parser.add_argument(
        "--force-download",
        action="store_true",
        help="忽略 tools/dict_cache/ 本地缓存，强制重新从网络下载。",
    )
    parser.add_argument(
        "--mirror",
        type=str,
        default="",
        help="可选的 GitHub 代理前缀（例如 https://ghproxy.net/），自动拼接到 Raw URL 前方。",
    )
    parser.add_argument(
        "--output",
        type=Path,
        default=root / "app" / "src" / "main" / "assets" / "ime_dict.db",
        help="输出 SQLite 数据库路径（默认: app/src/main/assets/ime_dict.db）。",
    )
    parser.add_argument(
        "--cache-dir",
        type=Path,
        default=Path(__file__).resolve().parent / "dict_cache",
        help="原始词库缓存目录（默认: tools/dict_cache）。",
    )
    parser.add_argument(
        "--insecure",
        action="store_true",
        help="禁用 SSL 证书校验（仅在受限代理环境下调试使用）。",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    start_time = time.perf_counter()
    args = parse_args(argv)

    rime_sources = [
        src for src in RIME_BASE_SOURCES if (not src.optional_ext or args.include_ext)
    ]
    all_sources = [*rime_sources, *OPENCC_SOURCES]

    ssl_context = create_ssl_context(args.insecure)
    output_path: Path = args.output.resolve()
    cache_dir: Path = args.cache_dir.resolve()

    print("=== LocalGboard 离线词库自动构建器 ===")
    print(f"缓存目录 : {cache_dir}")
    print(f"输出路径 : {output_path}")
    print(f"包含扩展 : {'是' if args.include_ext else '否'}")
    print(f"镜像前缀 : {args.mirror if args.mirror else '(无，直连 GitHub)'}")
    print("")

    downloaded_map: dict[str, Path] = {}
    for source in all_sources:
        downloaded_map[source.key] = download_file(
            source=source,
            cache_dir=cache_dir,
            mirror=args.mirror,
            force_download=args.force_download,
            ssl_context=ssl_context,
        )

    print("")
    rime_paths = [downloaded_map[src.key] for src in rime_sources]
    opencc_paths = [downloaded_map[src.key] for src in OPENCC_SOURCES]

    lexicon = parse_rime_dict(rime_paths)
    bigrams = build_bigrams(lexicon)
    opencc_map = parse_opencc_s2t(opencc_paths)
    counts = write_sqlite_database(output_path, lexicon, bigrams, opencc_map)

    elapsed = time.perf_counter() - start_time
    size_mb = output_path.stat().st_size / (1024 * 1024)

    print("")
    print("=== 构建完成统计报告 ===")
    print(f"  lexicon    : {counts['lexicon']:>10,} 行")
    print(f"  bigram     : {counts['bigram']:>10,} 行")
    print(f"  user_dict  : {counts['user_dict']:>10,} 行")
    print(f"  opencc_s2t : {counts['opencc_s2t']:>10,} 行")
    print(f"  最终体积   : {size_mb:>10.2f} MB")
    print(f"  总耗时     : {elapsed:>10.2f} 秒")
    print(f"  文件位置   : {output_path}")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except KeyboardInterrupt:
        print("\n[ABORT] 用户已取消构建。", file=sys.stderr)
        raise SystemExit(130)
    except Exception as exc:
        print(f"\n[ERROR] 构建失败: {exc}", file=sys.stderr)
        raise SystemExit(1)
