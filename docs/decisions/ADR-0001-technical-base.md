# ADR-0001: Техническая основа — форк v2rayNG + AndroidLibXrayLite + Xray-core

Статус: **принято (Claude Code), ждёт ревью ChatGPT и подтверждения лицензионного вопроса владельцем**
Дата: 2026-12-13

## Контекст
Нужен стабильный Android-клиент Xray с поддержкой VLESS/REALITY/XHTTP/Hysteria2, полного Xray JSON,
подписок с метаданными, переживающий годы обновлений ядра. Аудит: `docs/research/upstream-audit-2026-12.md`.

## Решение
- База приложения: **v2rayNG**, тег `2.4.6`, импортированный в `android/` без изменений
  (первый коммит импорта = чистый upstream, проверяется diff-ом с тегом).
- Ядро: **AndroidLibXrayLite `v26.12.11`** (`libv2ray.aar` из релиза, SHA-256 зафиксирован) → **Xray-core `v26.11.9`**.
- tun2socks: hev-socks5-tunnel `75dbc1e9` (как в upstream), собирается NDK `30.0.16248370`.
- Код Shpun — модуль `android/shpun` (namespace `online.shpyn.easy.shpun`), минимальные patch points в upstream.
- applicationId: `online.shpyn.easy` (предварительный).

Почему 2.4.6 (upstream prerelease), а не stable 2.3.15: 2.4.x — активная ветка, содержит фиксы гонок
start/stop ядра, на которые мы опираемся при авто-переключении сетей. Канал **stable** Shpun Easy будет
переходить на upstream-stable, как только 2.4.x получит stable-метку; до этого вся сборка — beta.

## Последствия
- Лицензия Shpun Easy — GPL-3.0; исходники каждой распространяемой версии должны быть доступны получателю.
- Обновление upstream: `tools/upstream/update-v2rayng.sh <tag>` → PR, конфликты только в patch points.
- Обновление ядра: смена `XRAY_LITE_TAG` + SHA-256 в `android/shpun-versions.properties`.
