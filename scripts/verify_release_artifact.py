#!/usr/bin/env python3
"""Static release checks for AntiESP 1.21.1 NeoForge.

This does not replace a Minecraft client/server acceptance test. It checks
source invariants, Mixin namespace declarations, config registration and,
when supplied, the contents of the packaged JAR.
"""
from __future__ import annotations

import argparse
import json
import re
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SOURCE_ROOT = ROOT / "src/main/java"
JAVA_ROOT = SOURCE_ROOT / "com/example/examplemod"
MIXIN_ROOT = JAVA_ROOT / "mixin"
RESOURCE_ROOT = ROOT / "src/main/resources"
ORE_FILE = JAVA_ROOT / "OreVisibilityManager.java"
CONFIGS = (
    "antiesp.mixins.json",
    "antiesp.create.mixins.json",
    "antiesp.sable.mixins.json",
)
ANNOTATIONS = {"Mixin", "Inject", "Redirect", "At", "Accessor", "Invoker"}


def split_top_level(value: str) -> list[str]:
    """Split annotation arguments on commas outside strings/nested delimiters."""
    result: list[str] = []
    start = 0
    stack: list[str] = []
    quote = False
    escaped = False
    pairs = {"(": ")", "[": "]", "{": "}"}
    for i, char in enumerate(value):
        if quote:
            if escaped:
                escaped = False
            elif char == "\\":
                escaped = True
            elif char == '"':
                quote = False
            continue
        if char == '"':
            quote = True
        elif char in pairs:
            stack.append(pairs[char])
        elif stack and char == stack[-1]:
            stack.pop()
        elif char == "," and not stack:
            result.append(value[start:i].strip())
            start = i + 1
    tail = value[start:].strip()
    if tail:
        result.append(tail)
    return result


def annotations(source: str):
    """Yield (name, argument_text, source_line) for relevant annotations."""
    pattern = re.compile(r"@(Mixin|Inject|Redirect|At|Accessor|Invoker)\b")
    for match in pattern.finditer(source):
        name = match.group(1)
        i = match.end()
        while i < len(source) and source[i].isspace():
            i += 1
        if i >= len(source) or source[i] != "(":
            yield name, "", source.count("\n", 0, match.start()) + 1
            continue
        start = i + 1
        depth = 1
        quote = False
        escaped = False
        i += 1
        while i < len(source) and depth:
            char = source[i]
            if quote:
                if escaped:
                    escaped = False
                elif char == "\\":
                    escaped = True
                elif char == '"':
                    quote = False
            else:
                if char == '"':
                    quote = True
                elif char == "(":
                    depth += 1
                elif char == ")":
                    depth -= 1
            i += 1
        if depth:
            raise ValueError(f"Unclosed @{name} annotation at line {source.count(chr(10), 0, match.start()) + 1}")
        yield name, source[start:i - 1], source.count("\n", 0, match.start()) + 1


def top_level_remap_false(args: str) -> bool:
    for item in split_top_level(args):
        if re.fullmatch(r"remap\s*=\s*false", item):
            return True
    return False


def fail(message: str, errors: list[str]) -> None:
    errors.append(message)
    print(f"FAIL: {message}")


def extract_method_body(source: str, signature: str) -> str | None:
    """Return one Java method body using balanced braces, or None."""
    match = re.search(signature, source, re.DOTALL)
    if not match:
        return None
    opening = source.find("{", match.end())
    if opening < 0:
        return None
    depth = 0
    for index in range(opening, len(source)):
        if source[index] == "{":
            depth += 1
        elif source[index] == "}":
            depth -= 1
            if depth == 0:
                return source[opening + 1:index]
    return None



def check_optional_dependency_metadata(metadata: str, source_label: str, errors: list[str]) -> None:
    """Require Create and Sable to be explicitly optional with declared tested ranges."""
    normalized = metadata.replace("${mod_id}", "antiesp")
    blocks = re.findall(
        r"(?ms)^\[\[dependencies\.antiesp\]\]\s*(.*?)(?=^\[\[|\Z)",
        normalized,
    )
    expected = {"create": "[6.0.10,6.1)", "sable": "[2.0.5,2.1)"}
    for mod_id, version_range in expected.items():
        body = next(
            (block for block in blocks if re.search(
                rf'(?m)^\s*modId\s*=\s*"{re.escape(mod_id)}"\s*$', block
            )),
            None,
        )
        if body is None:
            fail(f"{source_label}: missing {mod_id} dependency block", errors)
            continue
        if not re.search(r'(?m)^\s*type\s*=\s*"optional"\s*$', body):
            fail(f"{source_label}: {mod_id} must be type=optional", errors)
        if not re.search(
            rf'(?m)^\s*versionRange\s*=\s*"{re.escape(version_range)}"\s*$', body
        ):
            fail(f"{source_label}: {mod_id} version range must be {version_range}", errors)
        if not re.search(r'(?m)^\s*ordering\s*=\s*"AFTER"\s*$', body):
            fail(f"{source_label}: {mod_id} optional dependency should order AFTER", errors)
    if not re.search(r'requiredMods\s*=\s*\[\s*"create"\s*\]', normalized):
        fail(f"{source_label}: Create Mixin config must be gated by requiredMods=create", errors)
    if not re.search(r'requiredMods\s*=\s*\[\s*"sable"\s*\]', normalized):
        fail(f"{source_label}: Sable Mixin config must be gated by requiredMods=sable", errors)

def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--jar", type=Path, help="Optional built all.jar to inspect")
    args = parser.parse_args()
    errors: list[str] = []

    # Security regression: no face-connected vein walk may mark neighbours.
    ore_source = ORE_FILE.read_text(encoding="utf-8")
    forbidden = ("revealConnectedOreVein", "MAX_VEIN_REVEAL_SIZE", "ArrayDeque")
    for token in forbidden:
        if token in ore_source:
            fail(f"OreVisibilityManager still contains {token}", errors)
    if not re.search(r"ORE_DEBUG\s*=\s*false\s*;", ore_source):
        fail("ORE_DEBUG must be disabled by default", errors)
    if "revealSingleOreBlock" not in ore_source:
        fail("single-block reveal helper is missing", errors)
    if not re.search(r"private\s+void\s+markOreRevealed\s*\(", ore_source):
        fail("markOreRevealed must be private so other classes cannot bypass reveal checks", errors)
    if re.search(r"public\s+void\s+markOreRevealed\s*\(", ore_source):
        fail("markOreRevealed is still publicly callable", errors)

    # Candidate-queue performance regressions: there must be one shared
    # candidate array with independent fast-look/priority/background cursors.
    if "lookPriorityCandidates" in ore_source or "hiddenCandidates" in ore_source:
        fail("duplicate look-priority/background candidate lists remain", errors)
    if not re.search(r"List<BlockPos>\s+candidatePositions\s*=\s*new ArrayList", ore_source):
        fail("shared candidatePositions list is missing", errors)
    if "buildCandidateChunkOffsets()" not in ore_source or "CANDIDATE_CHUNK_OFFSETS" not in ore_source:
        fail("near-to-far static chunk traversal is missing", errors)
    if "candidatePositions.sort" in ore_source or "lookPriorityCandidates.sort" in ore_source:
        fail("candidate positions are still globally sorted during cache rebuild", errors)
    if "pendingHideUntil" in ore_source:
        fail("unused pendingHideUntil state remains", errors)

    revealed_body = extract_method_body(
        ore_source, r"private\s+void\s+markOreRevealed\s*\(.*?\)\s*"
    )
    if revealed_body is None or not re.search(
        r"if\s*\(data\.revealedOres\.add\(immutablePos\)\)\s*\{.*?invalidateCandidateCache\(data\)",
        revealed_body,
        re.DOTALL,
    ):
        fail("newly revealed ores must invalidate candidate membership exactly on first reveal", errors)

    invalidate_body = extract_method_body(
        ore_source, r"private\s+void\s+invalidateCandidateCache\s*\(.*?\)\s*"
    )
    if invalidate_body is None or not re.search(
        r"if\s*\(data\.candidateCacheDirty\)\s*\{\s*return;", invalidate_body
    ):
        fail("candidate-cache invalidation must be idempotent while already dirty", errors)

    record_visibility_body = extract_method_body(
        ore_source, r"private\s+boolean\s+recordVisibilityResult\s*\(.*?\)\s*"
    )
    if record_visibility_body is None or not re.search(
        r"if\s*\(!ORE_DEBUG\)\s*\{\s*return visible;", record_visibility_body
    ):
        fail("release mode must skip per-ore diagnostic map/counter updates", errors)

    mark_hidden_body = extract_method_body(
        ore_source, r"public\s+void\s+markOreHidden\s*\(.*?\)\s*"
    )
    if mark_hidden_body is None or re.search(
        r"invalidateCandidateCache|candidateCacheDirty|fastLookPending", mark_hidden_body
    ):
        fail("markOreHidden must not invalidate candidate caches", errors)

    reset_chunk_body = extract_method_body(
        ore_source, r"public\s+void\s+resetChunk\s*\(.*?\)\s*"
    )
    if reset_chunk_body is None:
        fail("could not isolate resetChunk implementation", errors)
    else:
        if not re.search(
            r"if\s*\(oresBySection\s*==\s*null\s*\|\|\s*oresBySection\.isEmpty\(\)\)\s*\{\s*return;",
            reset_chunk_body,
        ):
            fail("resetChunk must return without invalidation for an empty chunk-section index", errors)
        if "Map<Integer, Set<BlockPos>> oresBySection" not in reset_chunk_body:
            fail("resetChunk must remove the nested section index for the unloaded chunk", errors)
        if "removal.trackedChanged()" not in reset_chunk_body or "invalidateCandidateCache(data)" not in reset_chunk_body:
            fail("resetChunk must invalidate only after tracked ore data changed", errors)

    # The chunk index is nested by section Y. Both add/remove/unwatch paths
    # must maintain it so it remains the canonical source for candidate rebuilds.
    if not re.search(
        r"Map<Long,\s*Map<Integer,\s*Set<BlockPos>>>\s+oresByChunk",
        ore_source,
    ):
        fail("oresByChunk must be indexed by chunk and section Y", errors)
    if not re.search(
        r"computeIfAbsent\(chunkKey,\s*ignored\s*->\s*new HashMap<>\(\)\)\s*"
        r"\.computeIfAbsent\(sectionY,\s*ignored\s*->\s*new HashSet<>\(\)\)",
        ore_source,
    ):
        fail("new ore registrations must update the chunk/section index", errors)
    if "priorityAnchorSectionY" not in ore_source or "minimumCellGap" not in ore_source:
        fail("section-cell candidate-cache bounds are missing", errors)
    if "priorityAnchorSableContext" not in ore_source or "SableOreIntegration.isPlayerInSubLevelContext" not in ore_source:
        fail("Sable-transformed distance fallback is missing", errors)
    sable_source = (JAVA_ROOT / "SableOreIntegration.java").read_text(encoding="utf-8")
    if "getTrackingOrVehicleSubLevel(player)" not in sable_source or "isPlayerInSubLevelContext" not in sable_source:
        fail("Sable player-context detection helper is missing", errors)

    if not re.search(r"public\s+void\s+trackOres\s*\(", ore_source):
        fail("batched trackOres registration is missing", errors)
    if not re.search(r"public\s+boolean\[\]\s+isOreVisibleBatch\s*\(.*?List<BlockState>\s+sourceStates", ore_source, re.DOTALL):
        fail("batched isOreVisibleBatch evaluation with pre-read section states is missing", errors)

    expected_budgets = {
        "MAX_VISIBILITY_CHECKS_PER_TICK": 48,
        "MAX_FAST_LOOK_LOS_CHECKS_PER_TICK": 12,
        "MAX_PRIORITY_LOS_CHECKS_PER_TICK": 8,
    }
    for name, expected in expected_budgets.items():
        if not re.search(rf"{name}\s*=\s*{expected}\s*;", ore_source):
            fail(f"{name} changed from the baseline value {expected}", errors)

    print("PASS: one shared near-to-far candidate cache; no hidden-state invalidation; LOS budgets preserved")

    helper_match = re.search(
        r"private\s+List<BlockPos>\s+revealSingleOreBlock\s*\(.*?\n\s*}\n",
        ore_source,
        re.DOTALL,
    )
    if not helper_match:
        fail("could not isolate revealSingleOreBlock implementation", errors)
    else:
        helper_body = helper_match.group(0)
        forbidden_traversal = (
            ".above(", ".below(", ".north(", ".south(", ".east(", ".west(",
            "ArrayDeque", "queue", "while (", "for (",
        )
        for token in forbidden_traversal:
            if token in helper_body:
                fail(f"single-block reveal helper contains traversal token {token!r}", errors)

    print("PASS: no connected-vein traversal; direct reveal is private; ore debug is off by default")

    # Palette-copy regression: PalettedContainer.copy() preserves the source
    # palette's resize callback. Mutating such a copy can resize the source
    # while leaving the copied BitStorage at its old bit width.
    serializer_source = (JAVA_ROOT / "PersonalizedChunkSerializer.java").read_text(encoding="utf-8")
    if "originalStates.copy()" in serializer_source:
        fail("unsafe PalettedContainer.copy() is still used for mutable personalized sections", errors)
    if "copyPalettedContainerForMutation(originalStates)" not in serializer_source:
        fail("personalized sections do not use the independent palette-copy helper", errors)
    if "oreManager.trackOres(player, orePositions)" not in serializer_source:
        fail("chunk serializer does not batch-register section ores", errors)
    if "oreManager.isOreVisibleBatch(player, orePositions, oreStates)" not in serializer_source:
        fail("chunk serializer does not use batched ore-visibility evaluation with pre-read states", errors)
    if "oreManager.trackOre(player, worldPos)" in serializer_source or "oreManager.isOreVisible(player, worldPos)" in serializer_source:
        fail("per-ore manager calls remain in chunk serializer", errors)
    if "if (originalSection.maybeHas(ORE_BLOCK_PREDICATE))" not in serializer_source:
        fail("serializer must skip 4096-position scans when the section palette has no ore", errors)
    if "ORE_BLOCK_PREDICATE =" not in serializer_source:
        fail("shared ore-only palette predicate is missing", errors)
    palette_copy_start = serializer_source.find("copyPalettedContainerForMutation(")
    if palette_copy_start < 0:
        fail("could not find copyPalettedContainerForMutation helper", errors)
    else:
        # These operations are deliberately explicit and unique to this helper.
        for required in ("source.recreate()", "source.write(buffer)", "copy.read(buffer)", "buffer.release()"):
            if required not in serializer_source:
                fail(f"palette copy helper is missing {required}", errors)
    if not errors:
        print("PASS: personalized block palettes are copied with an independent resize handler")

    # Mixin references target NeoForge's Mojmap runtime directly.
    java_files = sorted(MIXIN_ROOT.rglob("*.java"))
    if not java_files:
        fail("no Mixin Java source files found", errors)
    annotation_count = 0
    for path in java_files:
        source = path.read_text(encoding="utf-8")
        for name, annotation_args, line in annotations(source):
            annotation_count += 1
            if name == "Mixin":
                # Java does not allow the single-element annotation shorthand
                # (SomeTarget.class) to be combined with named pairs (remap=false).
                # Require value = ... or targets = ... explicitly.
                mixin_items = split_top_level(annotation_args)
                if any("=" not in item for item in mixin_items):
                    fail(
                        f"{path.relative_to(ROOT)}:{line}: @Mixin arguments must use "
                        "named form, e.g. @Mixin(value = Target.class, remap = false)",
                        errors,
                    )
            if not top_level_remap_false(annotation_args):
                fail(f"{path.relative_to(ROOT)}:{line}: @{name} must declare remap = false", errors)
    print(f"PASS: inspected {annotation_count} Mixin annotations across {len(java_files)} source files")

    # All registered configs must parse and name source classes that exist.
    metadata = (RESOURCE_ROOT / "META-INF/neoforge.mods.toml").read_text(encoding="utf-8")
    check_optional_dependency_metadata(metadata, "source neoforge.mods.toml", errors)
    registered = re.findall(r'^\s*config\s*=\s*"([^"]+)"\s*$', metadata, re.MULTILINE)
    registered = [value.replace("${mod_id}", "antiesp") for value in registered]
    for config_name in CONFIGS:
        if config_name not in registered:
            fail(f"{config_name} is not registered in neoforge.mods.toml", errors)
        config_path = RESOURCE_ROOT / config_name
        try:
            config = json.loads(config_path.read_text(encoding="utf-8"))
        except (OSError, json.JSONDecodeError) as exc:
            fail(f"invalid Mixin config {config_name}: {exc}", errors)
            continue
        package = config.get("package", "")
        class_names = config.get("mixins", []) + config.get("client", []) + config.get("server", [])
        for class_name in class_names:
            source_path = SOURCE_ROOT / Path(*package.split(".")) / f"{class_name}.java"
            if not source_path.is_file():
                fail(f"{config_name} refers to missing source {source_path.relative_to(ROOT)}", errors)
    if not errors:
        print("PASS: all 3 Mixin configs parse, are registered, and resolve to source files")

    if args.jar:
        jar_path = args.jar if args.jar.is_absolute() else ROOT / args.jar
        if not jar_path.is_file():
            fail(f"JAR does not exist: {jar_path}", errors)
        else:
            try:
                with zipfile.ZipFile(jar_path) as jar:
                    names = set(jar.namelist())
                    required_entries = {
                        "META-INF/neoforge.mods.toml",
                        *{name for name in CONFIGS},
                        "META-INF/jarjar/metadata.json",
                        "META-INF/jarjar/sable-companion-common-1.21.1-1.6.0.jar",
                    }
                    for entry in sorted(required_entries - names):
                        fail(f"JAR missing required entry: {entry}", errors)
                    for java_file in java_files:
                        class_entry = "com/example/examplemod/mixin/" + java_file.stem + ".class"
                        if class_entry not in names:
                            fail(f"JAR missing Mixin class: {class_entry}", errors)
                    if "META-INF/neoforge.mods.toml" in names:
                        jar_metadata = jar.read("META-INF/neoforge.mods.toml").decode("utf-8")
                        check_optional_dependency_metadata(jar_metadata, "packaged JAR metadata", errors)
                print(f"PASS: inspected packaged JAR {jar_path.name}")
            except zipfile.BadZipFile as exc:
                fail(f"invalid JAR/ZIP: {exc}", errors)

    if errors:
        print(f"\nRelease checks failed: {len(errors)} issue(s).")
        return 1
    print("\nAll static release checks passed. This is not a gameplay stability test.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
