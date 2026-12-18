# Upstream v2rayNG в Shpun Easy

`android/` — копия [2dust/v2rayNG](https://github.com/2dust/v2rayNG) (GPL-3.0) плюс код Shpun.
Файлы `android/README.md`, `android/AGENTS.md`, `android/CLAUDE.md`, `android/GEMINI.md`, `android/CR.md` — **upstream**,
относятся к разработке v2rayNG; правила Shpun Easy — в корневых `AGENTS.md` / `CLAUDE.md`.

## Текущая база
| Компонент | Версия | Источник истины |
|---|---|---|
| v2rayNG | `2.4.6` (`acffdd53`) | `tools/upstream/versions.env` |
| AndroidLibXrayLite | `v26.12.11` (`2588aa7d`), `libv2ray.aar` sha256 `228e169a49c44a7f49474c8eff900201c035f2e1abe16088dfeeaee491544d20` | там же |
| Xray-core | `v26.11.9` (`676eaf66`) | go.mod AndroidLibXrayLite |
| hev-socks5-tunnel | `75dbc1e9` | gitlink upstream |

## Схема ветвей (vendor branch)
- `vendor/v2rayng` — **только** чистые импорты upstream (`git archive <tag>` → `android/`), один коммит на тег.
- `main` — мержит `vendor/v2rayng`; изменения Shpun живут только в `main`.
- Обновление: `tools/upstream/update-v2rayng.sh <tag>` → коммит в `vendor/v2rayng` → PR с merge в `main`;
  git выполняет трёхсторонний merge, конфликты возможны только в patch points ниже.

## Где код Shpun
- `V2rayNG/shpun-core/` — модуль Shpun (логика без Android UI: слоты, выбор сети, анти-флап, payload активации). Unit-тесты.
- `V2rayNG/app/src/shpun/` — flavor-overlay: `EasyMainActivity` (главный экран), брендинг (иконки, строки, уведомления), манифест.
- `V2rayNG/app/src/shpunDebug/` — тестовый публичный ключ активации (только debug).

## Patch points (изменения upstream-файлов), помечены `SHPUN-PATCH`
| Файл | Изменение | Почему |
|---|---|---|
| `V2rayNG/settings.gradle.kts` | `include(":shpun-core")` | подключение модуля |
| `V2rayNG/app/build.gradle.kts` | flavor `shpun` (applicationId `online.shpyn.easy`, version), имя APK и versionCode для shpun, `shpunImplementation(project(":shpun-core"))` | отдельный продукт без изменения playstore/fdroid |
| `V2rayNG/app/src/main/java/com/v2ray/ang/util/Utils.kt` | `isXray()` учитывает `online.shpyn.easy` | иначе генерация конфига тихо уходит в ветку «не Xray» (лишний HTTP inbound, сдвиг порта) |
| `V2rayNG/app/src/main/java/com/v2ray/ang/util/LogUtil.kt` + новый `util/LogRedactor.kt` (+ `test/.../LogRedactorTest.kt`) | все строки лога и stack trace проходят через `LogRedactor`: у http(s)-URL остаётся только хост, ссылки прокси и UUID скрываются | URL подписок и ссылки серверов — секреты; logcat попадает в bug report (#10) |
| `V2rayNG/app/src/main/java/com/v2ray/ang/handler/AngConfigManager.kt` | в `updateConfigViaSub` логируется GUID подписки вместо URL | там же (#10) |
| `V2rayNG/app/src/main/java/com/v2ray/ang/handler/AngConfigManager.kt` + новый `handler/SubscriptionResponseGate.kt` | перед разбором ответа подписки вызывается `SubscriptionResponseGate.gate?.check(...)`, после сохранения — `onAccepted(...)`; реализация задаётся meta-data `com.v2ray.ang.SUBSCRIPTION_RESPONSE_GATE` в манифесте и находится в любом процессе (UI, `:bg`, `:tasks`); объявлена, но не загрузилась → отклонять всё; в playstore/fdroid не объявлена | Shpun Easy отклоняет служебные ответы панели (HWIDNotSupported, лимит устройств, 0.0.0.0) до того, как они заменят рабочий слот, в том числе при фоновом обновлении (#8) |
| `V2rayNG/app/src/main/java/com/v2ray/ang/handler/AngConfigManager.kt` (`updateConfigViaSub` → `fetchSubscription`), `handler/SubscriptionResponseGate.kt` (`fallbackUrl`), `util/HttpUtil.kt` (`HttpStatusException`) | одна попытка загрузки вынесена в `fetchSubscription`; при временном сбое основного адреса (сеть, таймаут, 408/429/5xx, пустое или неразборчивое тело) один раз пробуется резервный адрес, который даёт шлюз дистрибутива, с теми же UA и заголовками; отказ (прочие 4xx, отклонение шлюзом) окончателен; сохранённый URL не переписывается. HTTP-ошибка выбрасывается как `HttpStatusException(code)` (подкласс `IOException`, прежний текст) | основной и резервный адрес каждой подписки (#25); без объявленного шлюза поведение upstream прежнее |
| `V2rayNG/app/src/main/java/com/v2ray/ang/handler/SubscriptionUpdater.kt` (`scheduleOne`, `UpdateTask.doWork`), `handler/SubscriptionResponseGate.kt` (`manages`, `runScheduled`, `ScheduledRun`) | подписки, которыми управляет шлюз дистрибутива, планируются без `NetworkType.CONNECTED` (с экспоненциальным backoff 5 мин); worker сам вызывает `runScheduled`: проверка сети, синхронное обновление, успех только после проверки и сохранения ответа, `Result.retry()` при временном сбое; `lastUpdated` не пишется до запроса, периодическая задача не заменяется изнутри себя. Прочие подписки — как в upstream | при включённом VPN JobScheduler не считал CONNECTIVITY выполненным и автообновление вставало (#25, Mi 9); без объявленного шлюза поведение upstream прежнее |
| `V2rayNG/app/src/main/java/com/v2ray/ang/core/CoreServiceManager.kt` (`startOverdueWatch`, отмена в `stopCoreLoop`), `handler/SubscriptionResponseGate.kt` (`watchOverdue`) | пока работает защита, служба раз в период, который задаёт дистрибутив, вызывает `gate.watchOverdue()`; без gate или при ответе 0 ничего не запускается | на Mi 9 готовая периодическая задача ждала больше часа при включённой защите; Shpun Easy догоняет просроченное обновление сам, без дублей с WorkManager (#25) |
| `V2rayNG/app/src/main/java/com/v2ray/ang/ui/mobile/compose/Brand.kt` (новый) + `compose/Theme.kt`, `main/component/MainDrawer.kt`, `vm/AboutViewModel.kt`, `ui/mobile/AboutActivity.kt` | `Brand.spec` по meta-data `com.v2ray.ang.BRAND`: фиксированная тёмная схема цветов (без dynamic color), акцент и цвета пинга, скрытые пункты меню, ссылки «О программе» (пустая ссылка скрывает пункт) и строка атрибуции upstream; логотип бренда не перекрашивается в белый; в playstore/fdroid не объявлен | расширенные экраны в стиле Shpun без форка; «Promotion» (реклама) и проверка обновлений v2rayNG скрыты; уведомление GPL/авторство v2rayNG сохранено (#17) |
| `V2rayNG/app/src/main/java/com/v2ray/ang/handler/NotificationManager.kt` | нажатие на уведомление VPN открывает экран запуска приложения (`getLaunchIntentForPackage`), а не `MainActivity` напрямую | в Shpun Easy из шторки открывался расширенный экран v2rayNG; в upstream-флейворах экран запуска и так `MainActivity` (#17) |
| `V2rayNG/app/build.gradle.kts` (`androidComponents.onVariants`) | во флейворе `shpun` не упаковываются `geoip.dat`, `geosite.dat`, `geoip-only-cn-private.dat` (из `libv2ray.aar`) и пресеты `custom_routing_*` | правила и geo-файлы Shpun Easy приходят из профиля маршрутизации подписки (#4); встроенные базы (~28 МБ, ориентированы на Китай) и пресеты не используются; playstore/fdroid без изменений |
| `V2rayNG/app/src/main/java/com/v2ray/ang/service/CoreTestService.kt` | запоминает последний `startId`; закончившаяся партия останавливает службу через `stopSelfResult(lastStartId)`, а не безусловным `stopSelf()` | гонка: служба останавливалась, когда за ней уже стоял новый `startForegroundService()`. Новая партия либо отменялась (все строки «нет ответа» без замера), либо система убивала `:tasks` с `ForegroundServiceDidNotStartInTimeException` — воспроизведено на эмуляторе 0.6.18 (#57) |
| `V2rayNG/app/src/main/java/com/v2ray/ang/AngApplication.kt`, `AppConfig.kt` (`PREF_LAST_FATAL`) | обработчик необработанных исключений сохраняет время, имя процесса и простое имя класса исключения, затем вызывает прежний обработчик | система для Java-сбоя пишет только «crash»; Shpun Easy показывает в «Настройках» строку о последнем сбое без адресов, токенов и конфигов (#57) |
| `V2rayNG/app/src/main/java/com/v2ray/ang/core/CoreServiceManager.kt` (`measureV2rayDelay`) | во флейворе `shpun` после замера отклика текущего подключения не вызывается `SpeedtestManager.getRemoteIPInfo()` | Shpun Easy показывает только время отклика; лишний запрос к внешнему сервису IP/страны не нужен (#57); playstore/fdroid без изменений |
| `V2rayNG/app/src/main/java/com/v2ray/ang/service/CoreVpnService.kt` (`configurePerAppProxy`, после `establish()`), `AppConfig.kt` (`PREF_SHPUN_DIRECT_APPS`, `PREF_SHPUN_VPN_LOCKDOWN`) + новый `util/PerAppPlan.kt` (+ `test/.../PerAppPlanTest.kt`) | список приложений VPN строит `PerAppPlan`: настройки per-app proxy upstream без изменений и инверсий плюс приложения, которые Shpun Easy отправляет напрямую (исключения; в режиме «только выбранные» они вычитаются из списка). После `establish()` записывается `isLockdownEnabled` | раздельное туннелирование Shpun Easy (#62): список хранится только на телефоне; при «Блокировать соединения без VPN» Android отрезает исключённые приложения от сети, экран Easy предупреждает. Без списка Easy поведение upstream прежнее |

Любой новый patch point добавляется в эту таблицу в том же коммите.

## Известные ограничения прототипа
- namespace/пакет кода остаётся `com.v2ray.ang` (переименование = массовый diff); JNI hev собирается с `PKGNAME=com/v2ray/ang/service`.
- Upstream экраны (расширенный режим) — цвета и ссылки Shpun через `Brand`; тексты upstream (язык устройства), пункты «Dynamic color» / «UI mode» в настройках не действуют. Доступны только из «Настройки → Расширенный режим».
- Во флейворе `shpun` манифестом отключены upstream-входы импорта `UrlSchemeActivity` (`v2rayng://install-*`, «Поделиться» текстом) и `ScScannerActivity`: они добавляли конфиги в общий список v2rayNG мимо слотов Easy. Подписки добавляются на экране «Подписки» Easy; позже — по коду из ЛК ShpunApp (#11).
- Авто-переключение слотов при смене сети работает, пока открыт главный экран (A-009 — перенос в сервисный процесс).
