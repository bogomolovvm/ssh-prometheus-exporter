# Roadmap: Spring Boot Device Metrics Exporter

## Контекст проекта (для AI-агента)

> Этот документ — пошаговый план разработки Spring Boot сервиса,
> который является **Prometheus Exporter-ом** для сотен/тысяч удалённых Linux-устройств.
>
> **Стек:** Java 17+, Spring Boot 3.x, Micrometer, JSch (SSH), YAML-конфиги, Prometheus, Grafana.
>
> **Принцип работы:**
> - Сервис подключается к устройствам по SSH
> - Выполняет shell-команды (grep, awk, sed и т.п.), которые возвращают одно число
> - Регистрирует результаты как `Gauge` метрики в Micrometer с label `host`
> - Prometheus скрейпит один эндпоинт `/actuator/prometheus` и получает тысячи метрик
> - Grafana строит дашборды на основе этих метрик
>
> **Важно для AI-агента:**
> - Не усложнять архитектуру раньше времени — каждый шаг строго изолирован
> - Метрики регистрируются через `Gauge.builder(...).tag("host", host).register(meterRegistry)`
> - Значения хранятся в `AtomicReference<Double>` и обновляются без перерегистрации
> - При недоступности устройства все его метрики → `Double.NaN`, `device_up` → `0.0`
> - Команды в конфиге должны возвращать **одно число** в stdout (trim → Double.parseDouble)

---

## Шаг 1. Минимальный рабочий прототип (1 устройство, хардкод)

**Цель:** убедиться, что Prometheus вообще видит кастомные метрики от Spring Boot.

**Что делаем:**
- [ ] Создать Spring Boot проект (spring-boot-starter-web, actuator, micrometer-registry-prometheus)
- [ ] Добавить зависимость JSch (`com.github.mwiede:jsch:0.2.17`)
- [ ] Написать `SshCommandExecutor` — один метод `execute(host, port, user, pass, command) → String`
- [ ] Написать `DeviceMetricsRegistry` — регистрирует N Gauge через `AtomicReference<Double>`
- [ ] Написать `CollectionScheduler` — `@Scheduled`, вызывает SSH, обновляет значения
- [ ] Хардкодить 1 устройство и 2-3 команды прямо в `application.yml`
- [ ] Проверить: `GET /actuator/prometheus` возвращает метрики с label `host`

**Ожидаемый результат:**
```
device_disk_usage_percent{host="192.168.1.10"} 73.5
device_cpu_load_1m{host="192.168.1.10"} 0.45
device_up{host="192.168.1.10"} 1.0
```

**Структура файлов после шага:**
```
ExporterApplication.java
SshCommandExecutor.java
DeviceMetricsRegistry.java
CollectionScheduler.java
application.yml
```

> **AI-агент:** реализуй минимально, без интерфейсов, без абстракций.
> Один класс = одна ответственность. Никакой БД, никакого REST API на этом шаге.

---

## Шаг 2. Конфигурация через YAML (несколько устройств)

**Цель:** убрать хардкод, вынести устройства и метрики в конфиг.

**Что делаем:**
- [ ] Создать `MetricDefinition` (POJO: name, help, command)
- [ ] Создать `DeviceConfig` (POJO: host, port, username, password, List<MetricDefinition>)
- [ ] Создать `ExporterProperties` с `@ConfigurationProperties(prefix = "exporter")`
  - поле `List<DeviceConfig> devices`
- [ ] Обновить `DeviceMetricsRegistry`: принимает `List<DeviceConfig>`, регистрирует Gauge для каждого
- [ ] Обновить `CollectionScheduler`: итерируется по всем устройствам (пока последовательно)
- [ ] Обновить `application.yml` — добавить список устройств

**Пример application.yml после шага:**
```yaml
exporter:
  collection-interval-ms: 60000
  devices:
    - host: 192.168.1.10
      username: monitor
      password: secret
      metrics:
        - name: device_disk_usage_percent
          help: "Disk usage on /data"
          command: "df /data | tail -1 | awk '{print $5}' | tr -d '%'"
    - host: 192.168.1.11
      username: monitor
      password: secret2
      metrics:
        - name: device_disk_usage_percent
          help: "Disk usage on /data"
          command: "df /data | tail -1 | awk '{print $5}' | tr -d '%'"
```

> **AI-агент:** используй `@ConfigurationProperties` + `@EnableConfigurationProperties`.
> Lombok `@Data` на POJO. Не добавляй валидацию на этом шаге — только загрузка.

---

## Шаг 3. Группы устройств

**Цель:** не дублировать команды для каждого устройства — вынести в переиспользуемые группы.

**Что делаем:**
- [ ] Создать `GroupConfig` (POJO: name, List<MetricDefinition>)
- [ ] Добавить в `ExporterProperties` поле `List<GroupConfig> groups`
- [ ] В `DeviceConfig` добавить поле `String group` (ссылка на имя группы)
- [ ] В `DeviceMetricsRegistry` при инициализации резолвить группу по имени
- [ ] Написать `GroupResolver` — `findByName(String name) → GroupConfig`

**Пример application.yml после шага:**
```yaml
exporter:
  groups:
    - name: ubuntu20
      metrics:
        - name: device_disk_usage_percent
          command: "df /data | tail -1 | awk '{print $5}' | tr -d '%'"
        - name: device_failed_logins_total
          command: "grep -c 'Failed password' /var/log/auth.log || echo 0"

    - name: centos7
      metrics:
        - name: device_disk_usage_percent
          command: "df /var | tail -1 | awk '{print $5}' | tr -d '%'"
        - name: device_failed_logins_total
          command: "grep -c 'Failed password' /var/log/secure || echo 0"

  devices:
    - host: 192.168.1.10
      group: ubuntu20
      username: monitor
      password: secret
    - host: 192.168.2.10
      group: centos7
      username: prometheus
      password: secret2
```

> **AI-агент:** группы и устройства в одном `application.yml`.
> Если устройство ссылается на несуществующую группу — бросать `IllegalStateException` при старте.

---

## Шаг 4. Дополнительные labels на устройство

**Цель:** в Grafana фильтровать не только по `host`, но и по `location`, `role`, `env`.

**Что делаем:**
- [ ] Добавить в `DeviceConfig` поле `Map<String, String> labels`
- [ ] В `DeviceMetricsRegistry` при регистрации Gauge добавлять все labels из `device.getLabels()`
- [ ] Проверить, что `{host="...", group="...", location="dc1", role="web"}` появляются в метриках

**Пример application.yml после шага:**
```yaml
devices:
  - host: 192.168.1.10
    group: ubuntu20
    username: monitor
    password: secret
    labels:
      location: dc1
      role: web
      env: prod
```

> **AI-агент:** labels добавляются через `Tags.of(device.getLabels().entrySet().stream()...)`
> или через цикл `.tag(key, value)`. Убедись, что cardinality не растёт бесконтрольно.

---

## Шаг 5. REST API для управления устройствами

**Цель:** добавлять/удалять устройства без перезапуска сервиса.

**Что делаем:**
- [ ] Создать `DeviceRepository` — простой `ConcurrentHashMap<String, DeviceConfig>` (host → device)
- [ ] Создать `DeviceController` с эндпоинтами:
  - `POST /api/devices` — добавить/обновить устройство
  - `DELETE /api/devices/{host}` — удалить устройство
  - `GET /api/devices` — список всех устройств и статус (`device_up`)
- [ ] `DeviceMetricsRegistry` регистрирует Gauge при `POST`, удаляет при `DELETE`
- [ ] `CollectionScheduler` берёт устройства из `DeviceRepository` (не из конфига)
- [ ] При старте загружать устройства из `application.yml` в `DeviceRepository`

**Пример запроса:**
```json
POST /api/devices
{
  "host": "192.168.3.10",
  "group": "ubuntu20",
  "username": "monitor",
  "password": "secret",
  "labels": {"location": "dc3", "role": "cache"}
}
```

> **AI-агент:** `MeterRegistry` не позволяет удалять метрики стандартным способом.
> Для удаления используй `meterRegistry.remove(meter)` — найди Meter по name + tags.
> Храни ссылку на зарегистрированный Gauge для последующего удаления.

---

## Шаг 6. Параллельный сбор метрик

**Цель:** сотни устройств не должны собираться последовательно — это займёт минуты.

**Что делаем:**
- [ ] Добавить `ThreadPoolTaskExecutor` bean в конфиг (размер пула из `application.yml`)
- [ ] В `CollectionScheduler` обернуть каждое устройство в `CompletableFuture.runAsync(..., executor)`
- [ ] Дождаться всех через `CompletableFuture.allOf(...).orTimeout(50, TimeUnit.SECONDS)`
- [ ] Добавить self-метрику: `exporter_collection_duration_seconds` (Timer)

**Пример конфига:**
```yaml
exporter:
  collection:
    interval-ms: 60000
    thread-pool-size: 50
    timeout-seconds: 50
```

> **AI-агент:** `@Scheduled` метод должен только запускать задачи и ждать.
> Сам `DeviceCollector.collect(device)` — синхронный, без изменений.
> Не используй `@Async` — управляй пулом явно через `CompletableFuture`.

---

## Шаг 7. SSH Connection Pool

**Цель:** не открывать новое SSH-соединение на каждый цикл сбора — дорогостоящая операция.

**Что делаем:**
- [ ] Создать `SshConnectionPool` — `ConcurrentHashMap<String, Session>` (host → Session)
- [ ] Метод `getSession(DeviceConfig) → Session` — возвращает существующую или создаёт новую
- [ ] Проверять `session.isConnected()` перед использованием, переподключать при разрыве
- [ ] `SshCommandExecutor` использует `SshConnectionPool` вместо создания Session каждый раз
- [ ] При удалении устройства (`DELETE /api/devices/{host}`) закрывать сессию из пула

> **AI-агент:** JSch Session потокобезопасна для открытия нескольких каналов.
> Используй `session.openChannel("exec")` для каждой команды, но один Session на устройство.
> При `JSchException` с кодом ошибки аутентификации — не реконнектить автоматически, логировать.

---

## Шаг 8. Grafana Dashboard

**Цель:** визуализировать сотни устройств эффективно.

**Что делаем:**
- [ ] Настроить Prometheus datasource в Grafana
- [ ] Создать Template Variables:
  - `$group` → `label_values(device_up, group)`
  - `$host` → `label_values(device_up{group=~"$group"}, host)` (multi-value, All)
- [ ] Создать панели:
  - **Stat:** `count(device_up{group=~"$group"} == 0)` — устройства DOWN (красный alert)
  - **Table:** все метрики всех устройств одной группы, цветовые пороги по колонкам
  - **Bar Gauge:** `topk(10, device_disk_usage_percent{group=~"$group"})` — топ загруженных
  - **Time Series:** `device_cpu_load_1m{host=~"$host"}` — динамика по выбранным хостам
- [ ] Настроить Row с `Repeat by: $host` для детального просмотра одного устройства
- [ ] Экспортировать дашборд в `dashboard.json`, добавить в репозиторий

> **AI-агент:** для Table панели используй Transformation `Join by field (host)` —
> это позволяет объединить несколько метрик в одну строку таблицы по label host.
> Пороги: disk > 80% = yellow, > 90% = red. device_up = 0 = red.

---

## Шаг 9. Безопасность и конфиг паролей

**Цель:** не хранить пароли в открытом виде в YAML и БД.

**Варианты (выбери один):**
- [ ] **A. Spring Cloud Vault** — пароли в Hashicorp Vault, Spring читает при старте
- [ ] **B. Jasypt** — шифрование значений прямо в `application.yml` (`ENC(...)`)
- [ ] **C. Environment Variables** — пароли передаются через env, не хранятся в файлах

**Что делаем (вариант B — проще всего):**
- [ ] Добавить `com.github.ulisesbocchio:jasypt-spring-boot-starter`
- [ ] Зашифровать пароли: `jasypt encrypt input="secret" password="masterkey"`
- [ ] В `application.yml`: `password: ENC(зашифрованное_значение)`
- [ ] Мастер-ключ передавать через env: `JASYPT_ENCRYPTOR_PASSWORD=masterkey`

> **AI-агент:** для prod-окружения предпочтителен вариант A (Vault).
> Вариант B подходит для dev/staging. Вариант C минималистичен, но неудобен для многих устройств.

---

## Шаг 10. Персистентность устройств (опционально)

**Цель:** устройства не теряются при перезапуске сервиса.

**Что делаем:**
- [ ] Добавить `spring-boot-starter-data-jpa` + `H2` (dev) или `PostgreSQL` (prod)
- [ ] Создать `@Entity Device` с полями (host, port, groupName, username, encryptedPassword, labels)
- [ ] Заменить `ConcurrentHashMap` в `DeviceRepository` на Spring Data `JpaRepository`
- [ ] При старте: загружать устройства из БД → регистрировать Gauge
- [ ] `POST /api/devices` → сохранять в БД перед регистрацией

> **AI-агент:** пароли в БД должны быть зашифрованы (см. Шаг 9).
> Labels хранить как `@ElementCollection Map<String, String>` или сериализовать в JSON-строку.
> H2 в памяти использовать только для тестов — для dev уже лучше H2 file-based или PostgreSQL.

---

## Порядок приоритетов

| Шаг | Приоритет | Трудозатраты | Без чего нельзя идти дальше |
|-----|-----------|-------------|------------------------------|
| 1. Прототип | 🔴 Критичный | ~2ч | — |
| 2. YAML конфиг | 🔴 Критичный | ~1ч | Шаг 1 |
| 3. Группы | 🟠 Высокий | ~1ч | Шаг 2 |
| 4. Labels | 🟠 Высокий | ~30м | Шаг 3 |
| 5. REST API | 🟡 Средний | ~2ч | Шаг 4 |
| 6. Параллелизм | 🟡 Средний | ~1ч | Шаг 5 |
| 7. SSH Pool | 🟢 Низкий | ~2ч | Шаг 6 |
| 8. Grafana | 🟠 Высокий | ~3ч | Шаг 1 |
| 9. Безопасность | 🟠 Высокий | ~1ч | Шаг 5 |
| 10. БД | 🟢 Низкий | ~2ч | Шаг 9 |

---

## Инвариант проекта (не меняется никогда)

> Эти правила — фундамент архитектуры. AI-агент должен их соблюдать на каждом шаге.

1. **Один `/actuator/prometheus` эндпоинт** — Prometheus скрейпит только его
2. **Каждая метрика содержит label `host`** — это обязательный минимум
3. **`device_up` всегда присутствует** — `1.0` = доступен, `0.0` = недоступен, `NaN` = нет данных
4. **Shell-команда возвращает одно число** — валидация при загрузке конфига
5. **Ошибка одного устройства не роняет цикл сбора** — `try/catch` на уровне `DeviceCollector`
6. **Метрика именуется `device_<название>`** — префикс `device_` обязателен для Grafana-фильтрации
