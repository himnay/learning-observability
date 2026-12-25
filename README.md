# <span style="color:hsl(200,80%,58%)">learning-observability — two ways to bring metrics to Prometheus</span>

A Spring Boot service measures itself: requests, memory, threads, and whatever you count yourself. Prometheus stores these numbers, and Grafana draws them. This project shows the two ways to get the numbers from the service into Prometheus:

- **`order-service` uses Micrometer's Prometheus registry.** Prometheus fetches the metrics from the service.
- **`payment-service` uses OpenTelemetry.** The service sends the metrics to Prometheus.

Both services appear in the same Grafana dashboard. They run on Spring Boot 4.1.2 and Java 27 (as of 2026).

<a id="table-of-contents"></a>
## <a name="h-00-table-of-contents"><img src="images/icons/heading/README/00-table-of-contents.svg" height="36" align="middle" alt="Table of contents"></a>

1. 🏗️ [How do the pieces fit together?](#1-how-the-pieces-fit)
2. 🚀 [Run it](#2-run-it)
3. 📥 [How does Prometheus get the metrics of order-service?](#3-order-service)
4. 📤 [How does Prometheus get the metrics of payment-service?](#4-payment-service)
5. ⚖️ [Micrometer vs OTLP vs Dynatrace: what is the difference?](#5-micrometer-otlp-dynatrace)
6. 🏷️ [Why do some metric names differ?](#6-metric-names)
7. 📈 [The dashboard](#7-the-dashboard)
8. 🧪 [Tests](#8-tests)

<a id="1-how-the-pieces-fit"></a>
## 1. 🏗️ <a name="h-01-how-do-the-pieces-fit-together"><img src="images/icons/heading/README/01-how-do-the-pieces-fit-together.svg" height="36" align="middle" alt="How do the pieces fit together?"></a>

```mermaid
flowchart LR
  P["payment-service<br/>:8086"] -->|"sends OTLP every 15 s"| M[("Prometheus<br/>:9095")]
  M -->|"fetches /actuator/prometheus<br/>every 15 s"| O["order-service<br/>:8085"]
  G["Grafana<br/>:3002"] -->|"asks with PromQL"| M
```

The arrows show who starts the call, and that is the main difference between the two services. Prometheus and Grafana run in Docker, the services run directly on your computer.

In both services, the code counts with Micrometer. `PaymentController` doesn't know anything about OpenTelemetry: only the dependency and the configuration are different.

<a id="2-run-it"></a>
## 2. 🚀 <a name="h-02-run-it"><img src="images/icons/heading/README/02-run-it.svg" height="36" align="middle" alt="Run it"></a>

You need Java 27 and Docker, and the repos `learning-bom` and `super-pom` installed in your local Maven repository.

```bash
docker compose -f docker/docker-compose.yml up -d    # Prometheus and Grafana
./mvnw verify                                        # build and test both services

java -jar order-service/target/order-service-0.0.1-SNAPSHOT.jar        # first terminal
java -jar payment-service/target/payment-service-0.0.1-SNAPSHOT.jar    # second terminal
./traffic.sh                                                           # third terminal: sends orders and payments
```

After about a minute, open the dashboard and choose a service at the top.

| What | URL | Login |
|---|---|---|
| Grafana | http://localhost:3002 | `admin` / `admin` |
| The dashboard in Grafana | http://localhost:3002/d/spring-boot-services | the same |
| Prometheus | http://localhost:9095 | none |

To send a request yourself:

```bash
curl -H 'Content-Type: application/json' -d '{"product":"book","quantity":2}' localhost:8085/orders
curl -H 'Content-Type: application/json' -d '{"amount":20}' localhost:8086/payments     # over 1000 is declined
```

Or import [insomnia-collection.json](insomnia/insomnia-collection.json) into Insomnia. It has these requests, and queries that show the result in Prometheus.

`docker compose -f docker/docker-compose.yml down` stops Prometheus and Grafana, and deletes the collected numbers.

<a id="3-order-service"></a>
## 3. 📥 <a name="h-03-how-does-prometheus-get-the-metrics-of-order-service"><img src="images/icons/heading/README/03-how-does-prometheus-get-the-metrics-of-order-service.svg" height="36" align="middle" alt="How does Prometheus get the metrics of order-service?"></a>

The service has two dependencies: `spring-boot-starter-actuator` measures and offers the endpoint, `micrometer-registry-prometheus` writes the numbers in the format of Prometheus. The endpoint must be opened in [application.yml](order-service/src/main/resources/application.yml), and [prometheus.yml](docker/prometheus/prometheus.yml) must have the address of the service.

Look at the result with `curl localhost:8085/actuator/prometheus`.

Prometheus notices when the service is gone. Stop it, and the query `up{job="order-service"}` changes from 1 to 0.

<a id="4-payment-service"></a>
## 4. 📤 <a name="h-04-how-does-prometheus-get-the-metrics-of-payment-service"><img src="images/icons/heading/README/04-how-does-prometheus-get-the-metrics-of-payment-service.svg" height="36" align="middle" alt="How does Prometheus get the metrics of payment-service?"></a>

For the metrics, one dependency is enough: `spring-boot-starter-opentelemetry`. The service sends its metrics in the OpenTelemetry format, OTLP, to the address in [application.yml](payment-service/src/main/resources/application.yml). Prometheus accepts them because it is started with `--web.enable-otlp-receiver` in [docker-compose.yml](docker/docker-compose.yml). It doesn't need to know the service.

Three settings make the result look like that of `order-service`:

| Setting | Without it |
|---|---|
| `base-time-unit: seconds` | times are in milliseconds, and the metrics get other names |
| `service.instance.id` | the label `instance` is missing, and two instances write into the same series |
| `management.metrics.tags.application` | the label `application` is missing, and the dashboard doesn't find the service |

The second dependency, `spring-boot-starter-actuator`, has nothing to do with sending. It offers `/actuator/health` and `/actuator/info`, which almost every service needs, for example for the health checks of Kubernetes.

There is no `up` for this service, because Prometheus never calls it. If it stops, its values just end. An alert for that needs `absent()`.

In a larger system, the services usually send to an OpenTelemetry Collector, which passes the metrics on. For the service, only the URL changes.

<a id="5-micrometer-otlp-dynatrace"></a>
## 5. ⚖️ <a name="h-05-micrometer-vs-otlp-vs-dynatrace-what-is-the-difference"><img src="images/icons/heading/README/05-micrometer-vs-otlp-vs-dynatrace-what-is-the-difference.svg" height="36" align="middle" alt="Micrometer vs OTLP vs Dynatrace: what is the difference?"></a>

In all three ways, the service measures with Micrometer. The difference is how the numbers leave the service:

- **Micrometer's Prometheus registry** (`order-service`) waits until Prometheus fetches them (pull).
- **OTLP** (`payment-service`) sends them in an open standard format (push).
- **The Dynatrace registry** also sends them, but in Dynatrace's own format (push). Many companies use it. This project doesn't.

<img src="images/micrometer-otlp-dynatrace.svg" width="1000" alt="Block diagram with three columns. Prometheus fetches the metrics of order-service (pull). payment-service sends its metrics to Prometheus by OTLP (push). A service with the Dynatrace registry sends its metrics to the Metrics API of Dynatrace (push). Your code is the same in all three.">

| | Micrometer | OTLP | Dynatrace registry |
|---|---|---|---|
| **Service here** | `order-service` | `payment-service` | none; only for comparison |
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
| **Metric names** | the usual ones, which most ready-made dashboards expect | [a few differ](#6-metric-names) | the names from the code, such as `orders.accepted` |
| **Jobs that run only for a short time** | can end before Prometheus fetches anything | send their last numbers when they stop normally | send their last numbers when they stop normally |
| **Change to another monitoring system** | it must understand the Prometheus format | change the URL, and if needed the login and `aggregation-temporality`, if the system accepts OTLP | change the library and the settings: only Dynatrace understands this format |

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

<a id="6-metric-names"></a>
## 6. 🏷️ <a name="h-06-why-do-some-metric-names-differ"><img src="images/icons/heading/README/06-why-do-some-metric-names-differ.svg" height="36" align="middle" alt="Why do some metric names differ?"></a>

The HTTP metrics have the same names on both ways. A few others don't, because Micrometer adds the unit to the name for Prometheus, and the OTLP way leaves out units such as "threads":

| Micrometer | OpenTelemetry |
|---|---|
| `jvm_threads_live_threads` | `jvm_threads_live` |
| `jvm_classes_loaded_classes` | `jvm_classes_loaded` |
| `process_files_open_files` | `process_files_open` |
| `http_server_requests_seconds_max` | `http_server_requests_max_seconds` |

The dashboard accepts both, for example with `{__name__=~"jvm_threads_live(_threads)?"}`.

**Be careful with names that end in `created`.** The Prometheus library reserves this ending and removes it: a counter `orders.created` becomes `orders_total`. That's why the counter here is called `orders.accepted`.

<a id="7-the-dashboard"></a>
## 7. 📈 <a name="h-07-the-dashboard"><img src="images/icons/heading/README/07-the-dashboard.svg" height="36" align="middle" alt="The dashboard"></a>

Grafana loads [spring-boot-services.json](docker/grafana/provisioning/dashboards/spring-boot-services.json) at the start. It comes from the dashboard of the `llm-gateway` project, without the panels about language models. New are two panels: requests per endpoint and status, and orders and payments.

The panel for orders and payments shows only what the selected service counts. The panels for garbage collection stay empty until the first collection.

To change the dashboard, edit it in Grafana, export it as JSON and replace the file.

<a id="8-tests"></a>
## 8. 🧪 <a name="h-08-tests"><img src="images/icons/heading/README/08-tests.svg" height="36" align="middle" alt="Tests"></a>

`./mvnw verify` needs no Docker. Each service has one test that starts it, sends requests and looks at the metrics:

- [OrderMetricsTest](order-service/src/test/java/com/org/observability/order/OrderMetricsTest.java) reads `/actuator/prometheus`.
- [PaymentMetricsTest](payment-service/src/test/java/com/org/observability/payment/PaymentMetricsTest.java) starts a small HTTP server in place of Prometheus and checks what the service sends.
