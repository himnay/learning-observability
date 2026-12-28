# <span style="color:hsl(200,80%,58%)">learning-observability — three ways to send metrics</span>

A Spring Boot service measures itself: requests, memory, threads, database connections, and whatever you count yourself. A monitoring system stores these numbers and draws them. This project shows three ways to get the numbers from the service to the monitoring system:

- **`order-service` uses Micrometer's Prometheus registry.** Prometheus fetches the metrics from the service.
- **`payment-service` uses OpenTelemetry.** The service sends the metrics to Prometheus.
- **`shipping-service` uses Micrometer's Dynatrace registry.** The service sends the metrics to Dynatrace.

The first two appear in the same Grafana dashboard, the third in Dynatrace. Splunk collects the logs of all three services. All services run on Spring Boot 4.1.2 and Java 27 (as of 2026).

<a id="table-of-contents"></a>
## <a name="h-00-table-of-contents"><img src="images/icons/heading/README/00-table-of-contents.svg" height="36" align="middle" alt="Table of contents"></a>

1. 🏗️ [How do the pieces fit together?](#1-how-the-pieces-fit)
2. 🚀 [Run it](#2-run-it)
3. 📥 [How does Prometheus get the metrics of order-service?](#3-order-service)
4. 📤 [How does Prometheus get the metrics of payment-service?](#4-payment-service)
5. 📮 [How does Dynatrace get the metrics of shipping-service?](#5-shipping-service)
6. ⚖️ [Micrometer vs OTLP vs Dynatrace: what is the difference?](#6-micrometer-otlp-dynatrace)
7. 🏷️ [Why do some metric names differ?](#7-metric-names)
8. 📈 [The dashboard](#8-the-dashboard)
9. 📜 [How do the logs get into Splunk?](#9-logs-in-splunk)
10. 🧪 [Tests](#10-tests)

<a id="1-how-the-pieces-fit"></a>
## 1. 🏗️ <a name="h-01-how-do-the-pieces-fit-together"><img src="images/icons/heading/README/01-how-do-the-pieces-fit-together.svg" height="36" align="middle" alt="How do the pieces fit together?"></a>

<img src="images/diagrams/readme-01-how-do-the-pieces-fit-together.jpg" width="931" alt="How do the pieces fit together?">

The arrows show who starts the call, and that is the main difference between the first two services. Prometheus, Grafana, PostgreSQL and Splunk run in Docker, the services run directly on your computer.

In all services, the code counts with Micrometer. `PaymentController` doesn't know anything about OpenTelemetry, and `ShipmentController` nothing about Dynatrace: only the dependency and the configuration are different.

Every service stores what it receives in one small table. All three use the same database, but each has its own schema, such as `observability_order`. Flyway creates the schema and the table at the first start, for example with [V1__create_orders.sql](order-service/src/main/resources/db/migration/V1__create_orders.sql).

<a id="2-run-it"></a>
## 2. 🚀 <a name="h-02-run-it"><img src="images/icons/heading/README/02-run-it.svg" height="36" align="middle" alt="Run it"></a>

You need Java 27 and Docker, and the repos `learning-bom` and `super-pom` installed in your local Maven repository.

Splunk starts only when you accept its [General Terms](https://www.splunk.com/en_us/legal/splunk-general-terms.html). If you do, copy `docker/.env.example` to `docker/.env` and remove the `#` before the two settings. Without this file, everything except Splunk works.

The database is the PostgreSQL 19 installed on the machine itself: `localhost:5432`, database `postgres`, user and password `admin`. All my projects share it, each with its own schema. On a new machine, [install PostgreSQL](https://www.postgresql.org/download/) and create the user with `sudo -u postgres psql -c "create role admin superuser login password 'admin'"`.

```bash
docker compose -f docker/docker-compose.yml up -d    # Prometheus, Grafana and Splunk
./mvnw verify                                        # build and test all services (the tests start their own PostgreSQL)

java -jar order-service/target/order-service-0.0.1-SNAPSHOT.jar        # first terminal
java -jar payment-service/target/payment-service-0.0.1-SNAPSHOT.jar    # second terminal
java -jar shipping-service/target/shipping-service-0.0.1-SNAPSHOT.jar  # third terminal
./traffic.sh                                                           # fourth terminal: sends requests to all three
```

After about a minute, open the dashboard and choose a service at the top.

<img src="images/tables/README/where-to-find-everything.webp" width="700" alt="Table: Where to find everything (Grafana, The dashboard in Grafana, Prometheus, Splunk, The dashboard in Splunk, PostgreSQL)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Where to find everything -->
| What | URL | Login |
|---|---|---|
| Grafana | http://localhost:3002 | `admin` / `admin` |
| The dashboard in Grafana | http://localhost:3002/d/spring-boot-services | the same |
| Prometheus | http://localhost:9095 | none |
| Splunk | http://localhost:8000 | `admin` / `observability` |
| The dashboard in Splunk | http://localhost:8000/app/learning_observability | the same |
| PostgreSQL | `jdbc:postgresql://localhost:5432/postgres` | `admin` / `admin` |

</details>

To send a request yourself:

```bash
curl -H 'Content-Type: application/json' -d '{"product":"book","quantity":2}' localhost:8085/orders
curl -H 'Content-Type: application/json' -d '{"amount":20}' localhost:8086/payments     # over 1000 is declined
curl -H 'Content-Type: application/json' -d '{"product":"book","country":"DE"}' localhost:8087/shipments

curl localhost:8085/orders      # the newest 20 from the database; also :8086/payments and :8087/shipments
```

Or import [insomnia-collection.json](insomnia/insomnia-collection.json) into Insomnia. It has these requests, and queries that show the result in Prometheus.

The containers start again by themselves together with Docker. To keep them stopped, run `docker compose -f docker/docker-compose.yml stop`. `docker compose -f docker/docker-compose.yml down -v` stops the containers, and deletes the collected numbers and the logs. PostgreSQL keeps running, because other projects use it too.

<a id="3-order-service"></a>
## 3. 📥 <a name="h-03-how-does-prometheus-get-the-metrics-of-order-service"><img src="images/icons/heading/README/03-how-does-prometheus-get-the-metrics-of-order-service.svg" height="36" align="middle" alt="How does Prometheus get the metrics of order-service?"></a>

For the metrics, the service has two dependencies: `spring-boot-starter-actuator` measures and offers the endpoint, `micrometer-registry-prometheus` writes the numbers in the format of Prometheus. The endpoint must be opened in [application.yml](order-service/src/main/resources/application.yml), and [prometheus.yml](docker/prometheus/prometheus.yml) must have the address of the service.

Look at the result with `curl localhost:8085/actuator/prometheus`.

Prometheus notices when the service is gone. Stop it, and the query `up{job="order-service"}` changes from 1 to 0.

<a id="4-payment-service"></a>
## 4. 📤 <a name="h-04-how-does-prometheus-get-the-metrics-of-payment-service"><img src="images/icons/heading/README/04-how-does-prometheus-get-the-metrics-of-payment-service.svg" height="36" align="middle" alt="How does Prometheus get the metrics of payment-service?"></a>

For the metrics, one dependency is enough: `spring-boot-starter-opentelemetry`. The service sends its metrics in the OpenTelemetry format, OTLP, to the address in [application.yml](payment-service/src/main/resources/application.yml). Prometheus accepts them because it is started with `--web.enable-otlp-receiver` in [docker-compose.yml](docker/docker-compose.yml). It doesn't need to know the service.

Three settings make the result look like that of `order-service`:

<img src="images/tables/README/what-happens-without-these-settings.webp" width="700" alt="Table: What happens without these settings? (base-time-unit: seconds, service.instance.id, management.metrics.tags.application)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: What happens without these settings? -->
| Setting | Without it |
|---|---|
| `base-time-unit: seconds` | times are in milliseconds, and the metrics get other names |
| `service.instance.id` | the label `instance` is missing, and two instances write into the same series |
| `management.metrics.tags.application` | the label `application` is missing, and the dashboard doesn't find the service |

</details>

The second dependency, `spring-boot-starter-actuator`, has nothing to do with sending. It offers `/actuator/health` and `/actuator/info`, which almost every service needs, for example for the health checks of Kubernetes.

There is no `up` for this service, because Prometheus never calls it. If it stops, its values just end. An alert for that needs `absent()`.

In a larger system, the services usually send to an OpenTelemetry Collector, which passes the metrics on. For the service, only the URL changes.

<a id="5-shipping-service"></a>
## 5. 📮 <a name="h-05-how-does-dynatrace-get-the-metrics-of-shipping-service"><img src="images/icons/heading/README/05-how-does-dynatrace-get-the-metrics-of-shipping-service.svg" height="36" align="middle" alt="How does Dynatrace get the metrics of shipping-service?"></a>

The dependency `micrometer-registry-dynatrace` sends the metrics to the Metrics API of Dynatrace, in Dynatrace's own text format. This is push, but not OTLP.

**Sending is off at first,** because it needs a Dynatrace account. To switch it on, start the service with these environment variables:

```bash
export DT_ENABLED=true
export DT_METRICS_URL=https://<environment-id>.live.dynatrace.com/api/v2/metrics/ingest
export DT_API_TOKEN=...        # needs the scope metrics.ingest; never commit it
```

If you leave out the URL, the service sends to a OneAgent on the same computer. The settings are in [application.yml](shipping-service/src/main/resources/application.yml).

In Dynatrace, your own metrics start with `shop.`, for example `shop.shipments.sent`. A counter line looks like this, and `delta` means "since the last delivery":

```text
shop.shipments.sent,application=shipping-service count,delta=1
```

This service doesn't appear in Grafana, because its metrics never reach Prometheus. Without Dynatrace, you can look at single numbers with `curl localhost:8087/actuator/metrics/shipments.sent`.

<a id="6-micrometer-otlp-dynatrace"></a>
## 6. ⚖️ <a name="h-06-micrometer-vs-otlp-vs-dynatrace-what-is-the-difference"><img src="images/icons/heading/README/06-micrometer-vs-otlp-vs-dynatrace-what-is-the-difference.svg" height="36" align="middle" alt="Micrometer vs OTLP vs Dynatrace: what is the difference?"></a>

In all three ways, the service measures with Micrometer. The difference is how the numbers leave the service:

- **Micrometer's Prometheus registry** (`order-service`) waits until Prometheus fetches them (pull).
- **OTLP** (`payment-service`) sends them in an open standard format (push).
- **The Dynatrace registry** (`shipping-service`) also sends them, but in Dynatrace's own format (push).

<img src="images/micrometer-otlp-dynatrace.svg" width="1000" alt="Block diagram with three columns. Prometheus fetches the metrics of order-service (pull). payment-service sends its metrics to Prometheus by OTLP (push). shipping-service sends its metrics to the Metrics API of Dynatrace (push). Your code is the same in all three.">

<img src="images/tables/README/micrometer-vs-otlp-vs-dynatrace-registry.webp" width="671" alt="Table: Micrometer vs OTLP vs Dynatrace registry (Service here, Who starts the call?, You add to the pom.xml, What is Actuator for?, Library with the registry class (1.17.2, as of 2026), Registry class, Package, …)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Micrometer vs OTLP vs Dynatrace registry -->
| | Micrometer | OTLP | Dynatrace registry |
|---|---|---|---|
| **Service here** | `order-service` | `payment-service` | `shipping-service` |
| **Who starts the call?** | Prometheus | the service | the service |
| **You add to the `pom.xml`** | `spring-boot-starter-actuator` and `micrometer-registry-prometheus` | `spring-boot-starter-actuator` and `spring-boot-starter-opentelemetry` | `spring-boot-starter-actuator` and `micrometer-registry-dynatrace` |
| **What is Actuator for?** | `/actuator/prometheus`, which Prometheus fetches, and `/actuator/health` and `/actuator/info` | only `/actuator/health` and `/actuator/info`; sending works without it | the same as for OTLP (in Spring Boot 3, the metrics need Actuator too) |
| **Library with the registry class** (1.17.2, as of 2026) | `micrometer-registry-prometheus`, added directly | `micrometer-registry-otlp`; you don't add it, `spring-boot-starter-opentelemetry` brings it in | `micrometer-registry-dynatrace`, added directly |
| **Registry class** | `PrometheusMeterRegistry` | `OtlpMeterRegistry` | `DynatraceMeterRegistry` |
| **Package** | `io.micrometer.prometheusmetrics` | `io.micrometer.registry.otlp` | `io.micrometer.dynatrace` |
| **Scheduler class** | none; Prometheus decides when | `PushMeterRegistry`, the parent class of `OtlpMeterRegistry` | `PushMeterRegistry`, also a parent class |
| **Class that sends** | none; Prometheus fetches | `OtlpHttpMetricsSender` | `DynatraceExporterV2` |
| **Address used** | `/actuator/prometheus` on the service | `/api/v1/otlp/v1/metrics` on Prometheus | `/api/v2/metrics/ingest` on Dynatrace, or the OneAgent on the same host |
| **Format** | Prometheus text format | OTLP, the open standard | Dynatrace's own text format |
| **Settings** | `management.endpoints.web.exposure.include` | `management.otlp.metrics.export.*` | `management.dynatrace.metrics.export.*` |
| **What does Prometheus need?** | the address of every service in `prometheus.yml` | only `--web.enable-otlp-receiver` | doesn't apply: the metrics go to Dynatrace, which needs an API token with the scope `metrics.ingest` |
| **Who sets the interval?** | Prometheus: `scrape_interval` | the service: `step` | the service: `step` |
| **What does a counter send?** | always the total since the start (cumulative) | the total by default; with `aggregation-temporality: delta` only the change since the last send. **Prometheus needs cumulative, Dynatrace needs delta** | always only the change since the last send (delta) |
| **Is the service down?** | `up` changes to 0 | there is no `up`; the values end, and an alert needs `absent()` | no `up` either; the values end |
| **Look at the metrics directly** | open the address in a browser | not possible; ask Prometheus | not possible; look in Dynatrace |
| **Metric names** | the usual ones, which most ready-made dashboards expect | [a few differ](#7-metric-names) | the names from the code, such as `orders.accepted` |
| **Jobs that run only for a short time** | can end before Prometheus fetches anything | send their last numbers when they stop normally | send their last numbers when they stop normally |
| **Change to another monitoring system** | it must understand the Prometheus format | change the URL, and if needed the login and `aggregation-temporality`, if the system accepts OTLP | change the library and the settings: only Dynatrace understands this format |

</details>

**Which classes do the work?** All three registry classes extend `MeterRegistry`. The controllers ask only for `MeterRegistry`, and Spring Boot passes in the right one, so the code is always the same.

How the sending works: `PushMeterRegistry` starts a Java `ScheduledExecutorService` with one thread, `otlp-metrics-publisher`. After every `step` (here 15 s) this thread calls `publish()` of `OtlpMeterRegistry`, which leaves the HTTP call to `OtlpHttpMetricsSender`, the "OTLP sender" in the diagram.

**Which one to choose?** If you only use Prometheus and it can reach your services, take the Prometheus registry: it is simpler, and you get `up` for free. Take OTLP if Prometheus can't reach the services, if they run only for a short time, or if you already send traces and logs to an OpenTelemetry Collector.

**And with Dynatrace?** There are two ways: the Dynatrace registry, and OTLP straight to Dynatrace. Dynatrace recommends OTLP for new projects (as of 2026). `payment-service` would need only other settings for that, not other code. This example isn't tested here, because it needs a Dynatrace account:

```yaml
management:
  otlp:
    metrics:
      export:
        url: https://<environment-id>.live.dynatrace.com/api/v2/otlp/v1/metrics
        aggregation-temporality: delta            # the default, cumulative, is rejected with HTTP 400
        headers:
          Authorization: "Api-Token ${DT_TOKEN}"  # the token needs the scope metrics.ingest
```

More in the Dynatrace documentation: [OTLP registry](https://docs.dynatrace.com/docs/ingest-from/extend-dynatrace/extend-metrics/ingestion-methods/micrometer/otlp-registry) and [Dynatrace registry](https://docs.dynatrace.com/docs/ingest-from/extend-dynatrace/extend-metrics/ingestion-methods/micrometer/dynatrace-registry).

<a id="7-metric-names"></a>
## 7. 🏷️ <a name="h-07-why-do-some-metric-names-differ"><img src="images/icons/heading/README/07-why-do-some-metric-names-differ.svg" height="36" align="middle" alt="Why do some metric names differ?"></a>

The HTTP metrics have the same names on both ways. A few others don't, because Micrometer adds the unit to the name for Prometheus, and the OTLP way leaves out units such as "threads":

<img src="images/tables/README/metric-names-that-differ.webp" width="700" alt="Table: Metric names that differ (jvm_threads_live_threads, jvm_classes_loaded_classes, process_files_open_files, http_server_requests_seconds_max)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Metric names that differ -->
| Micrometer | OpenTelemetry |
|---|---|
| `jvm_threads_live_threads` | `jvm_threads_live` |
| `jvm_classes_loaded_classes` | `jvm_classes_loaded` |
| `process_files_open_files` | `process_files_open` |
| `http_server_requests_seconds_max` | `http_server_requests_max_seconds` |

</details>

The dashboard accepts both, for example with `{__name__=~"jvm_threads_live(_threads)?"}`.

**Be careful with names that end in `created`.** The Prometheus library reserves this ending and removes it: a counter `orders.created` becomes `orders_total`. That's why the counter here is called `orders.accepted`.

<a id="8-the-dashboard"></a>
## 8. 📈 <a name="h-08-the-dashboard"><img src="images/icons/heading/README/08-the-dashboard.svg" height="36" align="middle" alt="The dashboard"></a>

Grafana loads [spring-boot-services.json](docker/grafana/provisioning/dashboards/spring-boot-services.json) at the start. It comes from the dashboard of the `llm-gateway` project, without the panels about language models. New are two panels: requests per endpoint and status, and orders and payments.

The panel for orders and payments shows only what the selected service counts. The panels for garbage collection stay empty until the first collection.

**The section "Database connections (Hikari)"** shows the connection pool. Spring Boot measures it by itself as soon as a service has a datasource:

<img src="images/tables/README/database-connections-hikari-what-to-look-for.webp" width="700" alt="Table: Database connections (Hikari): what to look for (Connections now and over time, Threads waiting, Timeouts, Average wait and average use)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Database connections (Hikari): what to look for -->
| Panel | What to look for |
|---|---|
| Connections now and over time | `active` close to `max`: the pool is nearly used up |
| Threads waiting | should be 0; if not, the pool is too small or connections are held too long |
| Timeouts | should be 0; each one is a failed request |
| Average wait and average use | a long use often means a slow query or too much work inside a transaction |

</details>

`active` is usually 0 here, because a query takes only a few milliseconds and Prometheus looks only every 15 seconds.

To change the dashboard, edit it in Grafana, export it as JSON and replace the file.

<a id="9-logs-in-splunk"></a>
## 9. 📜 <a name="h-09-how-do-the-logs-get-into-splunk"><img src="images/icons/heading/README/09-how-do-the-logs-get-into-splunk.svg" height="36" align="middle" alt="How do the logs get into Splunk?"></a>

Metrics tell you that something is wrong, logs tell you what happened. The services don't know Splunk: they write their logs, and Splunk collects them.

```text
logs/
├── order-service.log
├── payment-service.log
└── shipping-service.log
```

1. **The code logs as usual,** for example `log.atInfo().addKeyValue("orderId", order.id()).log("Order accepted")`. A key-value pair becomes a field of its own in Splunk.
2. **Spring Boot writes each log event twice:** as normal text to the console, and as one line of JSON to the log file. This needs no extra library and no `logback.xml`, only the settings under `logging` in [application.yml](order-service/src/main/resources/application.yml).
3. **Splunk reads the files.** The folder `logs` is mounted into the container (read-only), and [default.yml](docker/splunk/default.yml) says which files to read (`/logs/*.log`), how to read them, and that the events go to the index `services`. The log file of a new service is found without any change.

Start the services in the folder of this repo, as above, or set `LOG_DIR` to the full path of the folder `logs`. Otherwise the files end up where Splunk doesn't look. IntelliJ uses the right folder if you open this repo as the project.

**To see the logs,** open http://localhost:8000, choose "Search & Reporting" and search:

<img src="images/tables/README/searches-to-try-in-splunk.webp" width="700" alt="Table: Searches to try in Splunk (index=services, index=services service=payment-service level=WARN, index=services orderId=* followed by | table _time orderId quantity, index=services followed by | timechart count …)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: Searches to try in Splunk -->
| Search | Result |
|---|---|
| `index=services` | everything, newest first; new events appear after a few seconds |
| `index=services service=payment-service level=WARN` | declined payments |
| `index=services orderId=*` followed by `\| table _time orderId quantity` | accepted orders as a table |
| `index=services` followed by `\| timechart count by service` | log events over time, one line for each service |

</details>

Because the logs are JSON, Splunk knows fields such as `service`, `level` and `orderId` without any further setup. A stack trace stays in one event.

**The dashboard** at http://localhost:8000/app/learning_observability shows the same logs as numbers and charts: orders, payments and shipments, warnings and errors, starts and stops. Choose the time and the service at the top. A click on a warning opens the events behind it.

**The monitors** look at the logs every minute. Splunk calls them alerts:

<img src="images/tables/README/when-do-the-monitors-fire.webp" width="700" alt="Table: When do the monitors fire? (Errors in a service, Service stopped, Many payments declined, Many orders rejected)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: When do the monitors fire? -->
| Monitor | Fires when, in the last 5 minutes |
|---|---|
| Errors in a service | a service logged at least one `ERROR`; this includes a failed start |
| Service stopped | a service shut down and hasn't started again |
| Many payments declined | more than 30 % of at least 20 payments were declined |
| Many orders rejected | more than 25 % of at least 20 orders were invalid |

</details>

With `traffic.sh`, about 17 % of the payments and 10 % of the orders fail, so nothing fires. To see a monitor fire, stop a service with Ctrl+C and wait a minute.

A monitor that fired appears in the dashboard and in Splunk under "Activity > Triggered Alerts". It then stays silent for 10 minutes for this service. Nothing is sent by email, because that needs a mail server. A killed process (`kill -9`) logs nothing, so the logs can't show it. For that, Prometheus is the better place.

Dashboard and monitors are files in [docker/splunk/learning_observability](docker/splunk/learning_observability): [services_overview.xml](docker/splunk/learning_observability/default/data/ui/views/services_overview.xml) and [savedsearches.conf](docker/splunk/learning_observability/default/savedsearches.conf). After a change, run `docker compose -f docker/docker-compose.yml restart splunk`. What you change in Splunk's web interface stays in the container and wins over the files.

**If Splunk isn't running,** the services keep writing, and Splunk reads the rest of the files later. But every day, or after 10 MB, Spring Boot starts a new file and packs the old one (`.gz`). Splunk doesn't read packed files here, so it misses what it hasn't read by then. Packed files are deleted after 7 days.

**In production** it works the same way, only the reader is a separate program, a collector:

<img src="images/tables/README/how-do-the-logs-reach-splunk-in-production.webp" width="700" alt="Table: How do the logs reach Splunk in production? (a server, Kubernetes, OpenShift, Cloud Foundry)">

<details><summary>Table as text (to search, copy and use the links)</summary>

<!-- title: How do the logs reach Splunk in production? -->
| Where the service runs | It writes to | Who sends the logs to Splunk |
|---|---|---|
| a server | a log file | the Splunk Universal Forwarder on the same server, with a `monitor` setting like the one here |
| Kubernetes, OpenShift | the console | a collector on every node, such as Splunk's OpenTelemetry Collector |
| Cloud Foundry | the console | the platform, for example through a syslog drain |

</details>

Splunk Enterprise runs with a trial license for 60 days. After that, `down -v` and `up -d` give you a fresh one.

<a id="10-tests"></a>
## 10. 🧪 <a name="h-10-tests"><img src="images/icons/heading/README/10-tests.svg" height="36" align="middle" alt="Tests"></a>

`./mvnw verify` needs Docker: each test starts its own PostgreSQL with Testcontainers. Each service has a test that starts it, sends requests, reads the data back and looks at the metrics:

- [OrderMetricsTest](order-service/src/test/java/com/org/observability/order/OrderMetricsTest.java) reads `/actuator/prometheus`. It also checks the log file.
- [PaymentMetricsTest](payment-service/src/test/java/com/org/observability/payment/PaymentMetricsTest.java) starts a small HTTP server in place of Prometheus and checks what the service sends.
- [ShippingMetricsTest](shipping-service/src/test/java/com/org/observability/shipping/ShippingMetricsTest.java) does the same in place of Dynatrace. It hasn't been tested with a real Dynatrace account.
