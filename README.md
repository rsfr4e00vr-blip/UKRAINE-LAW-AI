# UKRAINE LAW AI ⚖️

Android-приложение — голосовой помощник по законодательству Украины.

## Возможности MVP
- Чат с голосовым вводом (`uk-UA`) и озвучиванием ответов.
- Локальная база правовых актов с офлайн-поиском после загрузки.
- AI-провайдеры: Anthropic, OpenAI, Gemini, OpenRouter, Groq, DeepSeek, Mistral и OpenAI-совместимый endpoint.
- История диалога и анализ `.txt`-документов.
- Зашифрованное хранение API-ключей средствами AndroidX Security Crypto.

## Сборка
Требуются JDK 17, Android SDK и Gradle 8.7.

```bash
gradle --no-daemon testDebugUnitTest
gradle --no-daemon assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`. GitHub Actions автоматически запускает тесты и сборку при push/PR в `main`; артефакт доступен в запуске workflow. Тег `v*` создаёт GitHub Release.

## Первый запуск
1. Откройте вкладку «Закони» и загрузите нужные правовые акты.
2. Для AI-ответов укажите собственный API-ключ в настройках.
3. Проверьте, что выбранная модель и endpoint поддерживаются вашим провайдером.

## Важно
Приложение — информационный инструмент, не адвокат и не замена индивидуальной юридической консультации. Перед принятием решения проверяйте действующую редакцию нормы на официальном портале Верховной Рады Украины.

См. [PROJECT_STATUS.md](PROJECT_STATUS.md) и [SECURITY.md](SECURITY.md).
