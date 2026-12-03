# AntiESP 1.0.0 — заметки к кандидату релиза

**Публичное имя:** AntiESP (Anti-Xray Protection)

**Mod ID:** `antiesp` — не меняется.

**Цель:** Minecraft 1.20.1, Forge 47.1.x, Java 17.

**Опционально:** Create 6.0.8.

**Не входит:** Sable и Aeronautics.

## Известное поведение Create

Пока контрапция Create собрана/движется, реальные ore states видны всем наблюдателям. Это сделано по прямому решению проекта, но является осознанным исключением из anti-Xray защиты: X-Ray клиент сможет прочитать руду внутри машины. После разборки стандартная per-player защита снова применяется.

## Известные блокеры публикации

- `ClientboundExplodePacket` affected-block positions пока не фильтруются per-player.
- Item entity spawn/metadata для предметов, выпавших из скрытой руды при взрыве, не проходят source-aware фильтрацию.
- Полная multiplayer packet matrix и spark-профилирование на 1/5/10 игроков ещё не закрыты.

См. `RELEASE-BLOCKERS-RU.md`. Подготовка публичного релиза намеренно заблокирована до устранения этих пунктов.

## Перед публикацией

После закрытия всех пунктов `RELEASE-BLOCKERS-RU.md` выполните `scripts/prepare-release.ps1`, пройдите все пункты `RELEASE-TEST-PLAN-RU.md`, затем проверьте production JAR в чистом Forge profile. Не публикуйте JAR только на основании `BUILD SUCCESSFUL`.
