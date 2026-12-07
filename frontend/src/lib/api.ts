export interface Product {
  productId: string;
  name: string;
  description: string;
  category: string;
  price: number;
  stock: number;
  imageUrl: string;
  version: number;
  updatedAt: string;
}

export interface OrderItem {
  productId: string;
  productName: string;
  quantity: number;
  unitPrice: number;
}

export interface Order {
  orderId: string;
  customerName: string;
  customerEmail: string;
  shippingAddress: string;
  paymentMethod: string;
  itemsJson: string;
  totalAmount: number;
  status: string;
  paymentId?: string;
  transactionRef?: string;
  trackingNumber?: string;
  cancellationReason?: string;
  version: number;
  createdAt: string;
  updatedAt: string;
}

export interface DomainEventRecord {
  eventId: string;
  aggregateId: string;
  eventType: string;
  version: number;
  occurredAt: string;
  payload: string;
}

export interface PaymentRecord {
  paymentId: string;
  orderId: string;
  amount: number;
  paymentMethod: string;
  status: string;
  transactionRef?: string;
  failureReason?: string;
  processedAt: string;
}

export interface ObservabilityOverview {
  prometheusReachable: boolean;
  prometheusUrl: string;
  services: Array<{
    name: string;
    port: number;
    status: string;
  }>;
  metrics: {
    ordersCreated: number | null;
    ordersConfirmed: number | null;
    ordersCancelled: number | null;
    eventsAppended: number | null;
    stockReserved: number | null;
    paymentsProcessed: number | null;
    redisCacheHits: number | null;
  };
}

const API_BASE = "/backend/api";

export async function fetchProducts(category?: string, q?: string): Promise<Product[]> {
  const params = new URLSearchParams();
  if (category && category !== "All") params.set("category", category);
  if (q) params.set("q", q);
  const query = params.toString() ? `?${params.toString()}` : "";
  const res = await fetch(`${API_BASE}/products${query}`, { cache: "no-store" });
  if (!res.ok) throw new Error("Failed to fetch products");
  return res.json();
}

export async function createProduct(body: {
  name: string;
  description: string;
  category: string;
  price: number;
  initialStock: number;
  imageUrl?: string;
}): Promise<Product> {
  const res = await fetch(`${API_BASE}/products`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body),
  });
  if (!res.ok) throw new Error("Failed to create product");
  return res.json();
}

export async function adjustProductStock(productId: string, delta: number, reason: string): Promise<Product> {
  const res = await fetch(`${API_BASE}/products/${productId}/stock`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ delta, reason }),
  });
  if (!res.ok) throw new Error("Failed to adjust stock");
  return res.json();
}

export async function fetchProductEvents(productId: string): Promise<DomainEventRecord[]> {
  const res = await fetch(`${API_BASE}/products/${productId}/events`, { cache: "no-store" });
  if (!res.ok) throw new Error("Failed to fetch product events");
  return res.json();
}

export async function fetchCart(sessionId: string): Promise<OrderItem[]> {
  const res = await fetch(`${API_BASE}/cart/${sessionId}`, { cache: "no-store" });
  if (!res.ok) return [];
  return res.json();
}

export async function addToCart(sessionId: string, item: OrderItem): Promise<OrderItem[]> {
  const res = await fetch(`${API_BASE}/cart/${sessionId}/items`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(item),
  });
  if (!res.ok) throw new Error("Failed to update Redis cart");
  return res.json();
}

export async function removeFromCart(sessionId: string, productId: string): Promise<OrderItem[]> {
  const res = await fetch(`${API_BASE}/cart/${sessionId}/items/${productId}`, {
    method: "DELETE",
  });
  if (!res.ok) throw new Error("Failed to remove cart item");
  return res.json();
}

export async function fetchOrders(): Promise<Order[]> {
  const res = await fetch(`${API_BASE}/orders`, { cache: "no-store" });
  if (!res.ok) throw new Error("Failed to fetch orders");
  return res.json();
}

export async function createOrder(payload: {
  customerName: string;
  customerEmail: string;
  shippingAddress: string;
  paymentMethod: string;
  items: OrderItem[];
  sessionId: string;
}): Promise<Order> {
  const res = await fetch(`${API_BASE}/orders`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(payload),
  });
  if (!res.ok) throw new Error("Failed to place order");
  return res.json();
}

export async function shipOrder(orderId: string): Promise<Order> {
  const res = await fetch(`${API_BASE}/orders/${orderId}/ship`, { method: "POST" });
  if (!res.ok) {
    const err = await res.json().catch(() => ({}));
    throw new Error(err.error || "Failed to ship order");
  }
  return res.json();
}

export async function cancelOrder(orderId: string, reason: string): Promise<Order> {
  const res = await fetch(`${API_BASE}/orders/${orderId}/cancel`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ reason }),
  });
  if (!res.ok) {
    const err = await res.json().catch(() => ({}));
    throw new Error(err.error || "Failed to cancel order");
  }
  return res.json();
}

export async function fetchOrderEvents(orderId: string): Promise<DomainEventRecord[]> {
  const res = await fetch(`${API_BASE}/orders/${orderId}/events`, { cache: "no-store" });
  if (!res.ok) throw new Error("Failed to fetch order events");
  return res.json();
}

export async function replayOrderAggregate(orderId: string): Promise<Record<string, unknown>> {
  const res = await fetch(`${API_BASE}/orders/${orderId}/replay`, { method: "POST" });
  if (!res.ok) throw new Error("Failed to replay aggregate");
  return res.json();
}

export interface StripeConfig {
  mode: string;
  currency: string;
  liveApiEnabled: boolean;
}

export async function fetchOrderById(orderId: string): Promise<Order | null> {
  const res = await fetch(`${API_BASE}/orders/${orderId}`, { cache: "no-store" });
  if (!res.ok) return null;
  return res.json();
}

export async function fetchPayments(): Promise<PaymentRecord[]> {
  const res = await fetch(`${API_BASE}/payments`, { cache: "no-store" });
  if (!res.ok) return [];
  return res.json();
}

export async function fetchPaymentByOrderId(orderId: string): Promise<PaymentRecord | null> {
  const res = await fetch(`${API_BASE}/payments/order/${orderId}`, { cache: "no-store" });
  if (!res.ok) return null;
  return res.json();
}

export async function fetchPaymentEvents(paymentId: string): Promise<DomainEventRecord[]> {
  const res = await fetch(`${API_BASE}/payments/${paymentId}/events`, { cache: "no-store" });
  if (!res.ok) return [];
  return res.json();
}

export async function fetchStripeConfig(): Promise<StripeConfig | null> {
  const res = await fetch(`${API_BASE}/payments/stripe/config`, { cache: "no-store" });
  if (!res.ok) return null;
  return res.json();
}

export async function fetchObservability(): Promise<ObservabilityOverview> {
  const res = await fetch("/api/prometheus", { cache: "no-store" });
  if (!res.ok) throw new Error("Failed to fetch observability data");
  return res.json();
}

export async function runPromQuery(query: string): Promise<{ ok: boolean; data?: unknown; error?: string }> {
  const res = await fetch(`/api/prometheus?query=${encodeURIComponent(query)}`, { cache: "no-store" });
  return res.json();
}
