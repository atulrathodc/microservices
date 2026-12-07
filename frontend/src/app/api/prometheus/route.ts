import { NextRequest, NextResponse } from "next/server";

export const dynamic = "force-dynamic";

function getPrometheusUrl(): string {
  return (
    process.env.PROMETHEUS_URL ||
    `http://${process.env.PROMETHEUS_HOST || "localhost"}:${process.env.PROMETHEUS_PORT || "9090"}`
  ).replace(/\/+$/, "");
}

function getPublicPrometheusUrl(): string {
  return (
    process.env.NEXT_PUBLIC_PROMETHEUS_URL ||
    `http://localhost:${process.env.PROMETHEUS_PORT || "9090"}`
  ).replace(/\/+$/, "");
}

function getServices() {
  return [
    {
      name: "api-gateway",
      port: Number(process.env.API_GATEWAY_PORT || 8080),
      url:
        process.env.API_GATEWAY_URL ||
        `http://${process.env.API_GATEWAY_HOST || "localhost"}:${process.env.API_GATEWAY_PORT || 8080}`,
    },
    {
      name: "product-service",
      port: Number(process.env.PRODUCT_SERVICE_PORT || 8081),
      url:
        process.env.PRODUCT_SERVICE_URL ||
        `http://${process.env.PRODUCT_SERVICE_HOST || "localhost"}:${process.env.PRODUCT_SERVICE_PORT || 8081}`,
    },
    {
      name: "order-service",
      port: Number(process.env.ORDER_SERVICE_PORT || 8082),
      url:
        process.env.ORDER_SERVICE_URL ||
        `http://${process.env.ORDER_SERVICE_HOST || "localhost"}:${process.env.ORDER_SERVICE_PORT || 8082}`,
    },
    {
      name: "payment-service",
      port: Number(process.env.PAYMENT_SERVICE_PORT || 8083),
      url:
        process.env.PAYMENT_SERVICE_URL ||
        `http://${process.env.PAYMENT_SERVICE_HOST || "localhost"}:${process.env.PAYMENT_SERVICE_PORT || 8083}`,
    },
  ];
}

async function queryProm(prometheusUrl: string, expr: string) {
  try {
    const res = await fetch(
      `${prometheusUrl}/api/v1/query?query=${encodeURIComponent(expr)}`,
      { cache: "no-store", signal: AbortSignal.timeout(2500) }
    );
    if (!res.ok) return { ok: false, error: `HTTP ${res.status}` };
    const data = await res.json();
    return { ok: true, data };
  } catch (e: unknown) {
    return { ok: false, error: e instanceof Error ? e.message : "Unreachable" };
  }
}

async function checkServiceHealth(name: string, port: number, baseUrl: string) {
  try {
    const res = await fetch(`${baseUrl.replace(/\/+$/, "")}/actuator/health`, {
      cache: "no-store",
      signal: AbortSignal.timeout(2000),
    });
    if (!res.ok) {
      return { name, port, status: "DOWN", details: `HTTP ${res.status}` };
    }
    const json = await res.json();
    return { name, port, status: json.status || "UP", details: json.components || {} };
  } catch {
    return { name, port, status: "DOWN", details: "Not reachable" };
  }
}

export async function GET(req: NextRequest) {
  const prometheusUrl = getPrometheusUrl();
  const publicPrometheusUrl = getPublicPrometheusUrl();
  const servicesConfig = getServices();
  const customQuery = req.nextUrl.searchParams.get("query");

  if (customQuery) {
    const result = await queryProm(prometheusUrl, customQuery);
    return NextResponse.json(result);
  }

  const [
    services,
    promUp,
    ordersCreated,
    ordersConfirmed,
    ordersCancelled,
    eventsAppended,
    stockReserved,
    paymentsProcessed,
    cacheHits,
  ] = await Promise.all([
    Promise.all(servicesConfig.map((s) => checkServiceHealth(s.name, s.port, s.url))),
    queryProm(prometheusUrl, "up"),
    queryProm(prometheusUrl, "sum(ecommerce_orders_created_total)"),
    queryProm(prometheusUrl, "sum(ecommerce_orders_confirmed_total)"),
    queryProm(prometheusUrl, "sum(ecommerce_orders_cancelled_total)"),
    queryProm(prometheusUrl, "sum(ecommerce_events_appended_total)"),
    queryProm(prometheusUrl, "sum(ecommerce_inventory_reserved_total)"),
    queryProm(prometheusUrl, "sum(ecommerce_payments_processed_total)"),
    queryProm(prometheusUrl, "sum(ecommerce_redis_cache_hits_total)"),
  ]);

  const extractScalar = (r: {
    ok: boolean;
    data?: { data?: { result?: Array<{ value?: [number, string] }> } };
  }) => {
    if (!r.ok) return null;
    const val = r.data?.data?.result?.[0]?.value?.[1];
    return val !== undefined ? Number(val) : 0;
  };

  return NextResponse.json({
    prometheusReachable: promUp.ok,
    prometheusUrl: `${publicPrometheusUrl}/query`,
    services,
    metrics: {
      ordersCreated: extractScalar(ordersCreated),
      ordersConfirmed: extractScalar(ordersConfirmed),
      ordersCancelled: extractScalar(ordersCancelled),
      eventsAppended: extractScalar(eventsAppended),
      stockReserved: extractScalar(stockReserved),
      paymentsProcessed: extractScalar(paymentsProcessed),
      redisCacheHits: extractScalar(cacheHits),
    },
  });
}
