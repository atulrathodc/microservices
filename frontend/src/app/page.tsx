"use client";

import React, { useEffect, useState, useCallback } from "react";
import {
  ShoppingCart,
  Package,
  Activity,
  History,
  CreditCard,
  Plus,
  Trash2,
  RefreshCw,
  Truck,
  XCircle,
  CheckCircle2,
  Clock,
  RotateCcw,
  ExternalLink,
  Search,
  Database,
  Loader2,
  ShieldCheck,
  AlertCircle,
} from "lucide-react";
import {
  Product,
  OrderItem,
  Order,
  PaymentRecord,
  StripeConfig,
  DomainEventRecord,
  ObservabilityOverview,
  fetchProducts,
  createProduct,
  adjustProductStock,
  fetchProductEvents,
  fetchCart,
  addToCart,
  removeFromCart,
  fetchOrders,
  fetchOrderById,
  createOrder,
  shipOrder,
  cancelOrder,
  fetchOrderEvents,
  replayOrderAggregate,
  fetchPayments,
  fetchPaymentByOrderId,
  fetchPaymentEvents,
  fetchStripeConfig,
  fetchObservability,
  runPromQuery,
} from "@/lib/api";

type Tab = "store" | "orders" | "payments" | "observability";

interface StripeCardPreset {
  token: string;
  label: string;
  number: string;
  expiry: string;
  cvc: string;
  outcome: "success" | "decline";
}

const STRIPE_TEST_CARDS: StripeCardPreset[] = [
  { token: "pm_card_visa", label: "Visa (Success)", number: "4242 4242 4242 4242", expiry: "12/30", cvc: "123", outcome: "success" },
  { token: "pm_card_mastercard", label: "Mastercard (Success)", number: "5555 5555 5555 4444", expiry: "12/30", cvc: "456", outcome: "success" },
  { token: "pm_card_amex", label: "Amex (Success)", number: "3782 8224 6310 005", expiry: "12/30", cvc: "1234", outcome: "success" },
  { token: "pm_card_chargeDeclined", label: "Generic Decline (Saga Rollback)", number: "4000 0000 0000 0002", expiry: "12/30", cvc: "123", outcome: "decline" },
  { token: "pm_card_chargeDeclinedInsufficientFunds", label: "Insufficient Funds (Saga Rollback)", number: "4000 0000 0000 9995", expiry: "12/30", cvc: "123", outcome: "decline" },
  { token: "pm_card_chargeDeclinedExpiredCard", label: "Expired Card (Saga Rollback)", number: "4000 0000 0000 0069", expiry: "01/22", cvc: "123", outcome: "decline" },
  { token: "pm_card_chargeDeclinedIncorrectCvc", label: "Incorrect CVC (Saga Rollback)", number: "4000 0000 0000 0127", expiry: "12/30", cvc: "999", outcome: "decline" },
];

function resolveTokenFromCardNumber(rawNumber: string, fallbackToken: string): string {
  const digits = rawNumber.replace(/\D/g, "");
  if (digits.endsWith("0002")) return "pm_card_chargeDeclined";
  if (digits.endsWith("9995")) return "pm_card_chargeDeclinedInsufficientFunds";
  if (digits.endsWith("0069")) return "pm_card_chargeDeclinedExpiredCard";
  if (digits.endsWith("0127")) return "pm_card_chargeDeclinedIncorrectCvc";
  if (digits.startsWith("5555")) return "pm_card_mastercard";
  if (digits.startsWith("3782")) return "pm_card_amex";
  if (digits.startsWith("4242")) return "pm_card_visa";
  return fallbackToken;
}

function getSessionId(): string {
  if (typeof window === "undefined") return "default-session";
  let sid = localStorage.getItem("eventshop_session_id");
  if (!sid) {
    sid = "sess-" + Math.random().toString(36).substring(2, 10);
    localStorage.setItem("eventshop_session_id", sid);
  }
  return sid;
}

const STATUS_BADGE: Record<string, string> = {
  PENDING: "bg-amber-100 text-amber-800 border-amber-200",
  STOCK_RESERVED: "bg-blue-100 text-blue-800 border-blue-200",
  CONFIRMED: "bg-emerald-100 text-emerald-800 border-emerald-200",
  SHIPPED: "bg-indigo-100 text-indigo-800 border-indigo-200",
  CANCELLED: "bg-rose-100 text-rose-800 border-rose-200",
  SUCCEEDED: "bg-emerald-100 text-emerald-800 border-emerald-200",
  FAILED: "bg-rose-100 text-rose-800 border-rose-200",
};

export default function HomePage() {
  const [tab, setTab] = useState<Tab>("store");
  const [sessionId, setSessionId] = useState("default-session");

  // Store state
  const [products, setProducts] = useState<Product[]>([]);
  const [category, setCategory] = useState("All");
  const [searchQuery, setSearchQuery] = useState("");
  const [cart, setCart] = useState<OrderItem[]>([]);
  const [cartOpen, setCartOpen] = useState(false);
  const [newProductOpen, setNewProductOpen] = useState(false);
  const [selectedProductEvents, setSelectedProductEvents] = useState<{
    product: Product;
    events: DomainEventRecord[];
  } | null>(null);

  // Checkout & Stripe card form
  const [customerName, setCustomerName] = useState("Atul Sharma");
  const [customerEmail, setCustomerEmail] = useState("atul@example.com");
  const [shippingAddress, setShippingAddress] = useState("42 Arera Colony, Bhopal, MP");
  const [paymentMethod, setPaymentMethod] = useState("pm_card_visa");
  const [cardNumber, setCardNumber] = useState("4242 4242 4242 4242");
  const [cardExpiry, setCardExpiry] = useState("12/30");
  const [cardCvc, setCardCvc] = useState("123");
  const [placingOrder, setPlacingOrder] = useState(false);
  const [stripeConfig, setStripeConfig] = useState<StripeConfig | null>(null);

  // Live Payment Processing Modal state
  const [processingModal, setProcessingModal] = useState<{
    orderId: string;
    amount: number;
    cardNumber: string;
    order: Order | null;
    payment: PaymentRecord | null;
    settled: boolean;
  } | null>(null);

  // New Product form
  const [npName, setNpName] = useState("");
  const [npDesc, setNpDesc] = useState("");
  const [npCategory, setNpCategory] = useState("Electronics");
  const [npPrice, setNpPrice] = useState("99.99");
  const [npStock, setNpStock] = useState("20");

  // Orders & Event Sourcing state
  const [orders, setOrders] = useState<Order[]>([]);
  const [selectedOrderId, setSelectedOrderId] = useState<string | null>(null);
  const [orderEvents, setOrderEvents] = useState<DomainEventRecord[]>([]);
  const [replaySnapshot, setReplaySnapshot] = useState<Record<string, unknown> | null>(null);

  // Payments tab state
  const [payments, setPayments] = useState<PaymentRecord[]>([]);
  const [selectedPaymentId, setSelectedPaymentId] = useState<string | null>(null);
  const [paymentEvents, setPaymentEvents] = useState<DomainEventRecord[]>([]);

  // Observability state
  const [obs, setObs] = useState<ObservabilityOverview | null>(null);
  const [promExpr, setPromExpr] = useState("ecommerce_events_appended_total");
  const [promResult, setPromResult] = useState<string>("");

  // Toast
  const [toast, setToast] = useState<string | null>(null);
  const showToast = (msg: string) => {
    setToast(msg);
    setTimeout(() => setToast(null), 3500);
  };

  const loadProducts = useCallback(async () => {
    try {
      const data = await fetchProducts(category, searchQuery);
      setProducts(data);
    } catch {
      // backend might be starting up
    }
  }, [category, searchQuery]);

  const loadOrders = useCallback(async () => {
    try {
      const data = await fetchOrders();
      setOrders(data);
    } catch {
      // ignore
    }
  }, []);

  const loadPayments = useCallback(async () => {
    try {
      const [list, cfg] = await Promise.all([fetchPayments(), fetchStripeConfig()]);
      setPayments(list);
      if (cfg) setStripeConfig(cfg);
    } catch {
      // ignore
    }
  }, []);

  const loadObs = useCallback(async () => {
    try {
      const data = await fetchObservability();
      setObs(data);
    } catch {
      // ignore
    }
  }, []);

  useEffect(() => {
    const sid = getSessionId();
    setSessionId(sid);
    fetchCart(sid).then(setCart).catch(() => {});
    fetchStripeConfig().then((cfg) => cfg && setStripeConfig(cfg)).catch(() => {});
  }, []);

  useEffect(() => {
    loadProducts();
  }, [loadProducts]);

  useEffect(() => {
    if (tab === "orders") {
      loadOrders();
      const timer = setInterval(loadOrders, 2500);
      return () => clearInterval(timer);
    }
    if (tab === "payments") {
      loadPayments();
      const timer = setInterval(loadPayments, 2500);
      return () => clearInterval(timer);
    }
    if (tab === "observability") {
      loadObs();
      const timer = setInterval(loadObs, 5000);
      return () => clearInterval(timer);
    }
  }, [tab, loadOrders, loadPayments, loadObs]);

  useEffect(() => {
    if (!selectedOrderId) return;
    fetchOrderEvents(selectedOrderId).then(setOrderEvents).catch(() => {});
  }, [selectedOrderId, orders]);

  useEffect(() => {
    if (!selectedPaymentId) return;
    fetchPaymentEvents(selectedPaymentId).then(setPaymentEvents).catch(() => {});
  }, [selectedPaymentId, payments]);

  // Poll live payment & saga processing when the processing modal is open
  useEffect(() => {
    if (!processingModal || processingModal.settled) return;

    let attempts = 0;
    const interval = setInterval(async () => {
      attempts += 1;
      try {
        const [latestOrder, latestPayment] = await Promise.all([
          fetchOrderById(processingModal.orderId),
          fetchPaymentByOrderId(processingModal.orderId),
        ]);
        const isDone =
          latestOrder?.status === "CONFIRMED" ||
          latestOrder?.status === "SHIPPED" ||
          latestOrder?.status === "CANCELLED" ||
          attempts >= 20;

        setProcessingModal((prev) =>
          prev
            ? {
                ...prev,
                order: latestOrder || prev.order,
                payment: latestPayment || prev.payment,
                settled: isDone,
              }
            : null
        );

        if (isDone) {
          clearInterval(interval);
          loadOrders();
          loadPayments();
          loadProducts();
        }
      } catch {
        // keep polling briefly
      }
    }, 600);

    return () => clearInterval(interval);
  }, [processingModal, loadOrders, loadPayments, loadProducts]);

  const handleSelectPreset = (token: string) => {
    setPaymentMethod(token);
    const preset = STRIPE_TEST_CARDS.find((c) => c.token === token);
    if (preset) {
      setCardNumber(preset.number);
      setCardExpiry(preset.expiry);
      setCardCvc(preset.cvc);
    }
  };

  const handleAddToCart = async (p: Product) => {
    try {
      const updated = await addToCart(sessionId, {
        productId: p.productId,
        productName: p.name,
        quantity: 1,
        unitPrice: p.price,
      });
      setCart(updated);
      showToast(`Added ${p.name} to Redis cart`);
    } catch {
      showToast("Could not connect to Order Service");
    }
  };

  const handleRemoveFromCart = async (productId: string) => {
    try {
      const updated = await removeFromCart(sessionId, productId);
      setCart(updated);
    } catch {
      showToast("Failed to update cart");
    }
  };

  const handlePlaceOrder = async (e: React.FormEvent) => {
    e.preventDefault();
    if (cart.length === 0) return;
    setPlacingOrder(true);
    const resolvedToken = resolveTokenFromCardNumber(cardNumber, paymentMethod);
    const total = cartTotal;
    try {
      const order = await createOrder({
        customerName,
        customerEmail,
        shippingAddress,
        paymentMethod: resolvedToken,
        items: cart,
        sessionId,
      });
      setCart([]);
      setCartOpen(false);
      setSelectedOrderId(order.orderId);
      setProcessingModal({
        orderId: order.orderId,
        amount: total,
        cardNumber,
        order,
        payment: null,
        settled: false,
      });
      loadOrders();
    } catch (err: unknown) {
      showToast(err instanceof Error ? err.message : "Order failed");
    } finally {
      setPlacingOrder(false);
    }
  };

  const handleRestock = async (p: Product) => {
    try {
      await adjustProductStock(p.productId, 5, "Manual restock (+5)");
      await loadProducts();
      showToast(`Restocked ${p.name} (+5 via StockAdjusted event)`);
    } catch {
      showToast("Failed to restock");
    }
  };

  const handleCreateProduct = async (e: React.FormEvent) => {
    e.preventDefault();
    try {
      await createProduct({
        name: npName,
        description: npDesc,
        category: npCategory,
        price: Number(npPrice),
        initialStock: Number(npStock),
      });
      setNewProductOpen(false);
      setNpName("");
      setNpDesc("");
      await loadProducts();
      showToast("Created product via ProductCreated event!");
    } catch {
      showToast("Failed to create product");
    }
  };

  const handleInspectProductEvents = async (p: Product) => {
    const events = await fetchProductEvents(p.productId);
    setSelectedProductEvents({ product: p, events });
  };

  const handleShip = async (orderId: string) => {
    try {
      await shipOrder(orderId);
      showToast(`Order ${orderId} shipped!`);
      loadOrders();
    } catch (e: unknown) {
      showToast(e instanceof Error ? e.message : "Ship failed");
    }
  };

  const handleCancel = async (orderId: string) => {
    try {
      await cancelOrder(orderId, "Cancelled from UI");
      showToast(`Order ${orderId} cancelled — stock released via Kafka!`);
      loadOrders();
      setTimeout(loadProducts, 1000);
    } catch (e: unknown) {
      showToast(e instanceof Error ? e.message : "Cancel failed");
    }
  };

  const handleReplay = async (orderId: string) => {
    try {
      const snap = await replayOrderAggregate(orderId);
      setReplaySnapshot(snap);
      showToast(`Replayed ${snap.eventsReplayed} events from H2 Event Store`);
    } catch {
      showToast("Replay failed");
    }
  };

  const handleRunProm = async (e: React.FormEvent) => {
    e.preventDefault();
    const res = await runPromQuery(promExpr);
    setPromResult(JSON.stringify(res, null, 2));
  };

  const cartCount = cart.reduce((acc, i) => acc + i.quantity, 0);
  const cartTotal = cart.reduce((acc, i) => acc + i.unitPrice * i.quantity, 0);
  const categories = [
    "All",
    "Electronics",
    "Audio",
    "Furniture",
    "Home",
    "Accessories",
    "Fashion",
    "Fitness",
    "Books",
  ];

  // Helper flags for live payment processing modal steps
  const modalOrderStatus = processingModal?.order?.status || "PENDING";
  const modalPaymentStatus = processingModal?.payment?.status || null;
  const step1Done = true;
  const step2Done =
    modalOrderStatus === "STOCK_RESERVED" ||
    modalOrderStatus === "CONFIRMED" ||
    modalOrderStatus === "SHIPPED" ||
    Boolean(modalPaymentStatus);
  const step2Failed = modalOrderStatus === "CANCELLED" && !modalPaymentStatus;
  const step3Done = modalPaymentStatus === "SUCCEEDED";
  const step3Failed = modalPaymentStatus === "FAILED";

  return (
    <div className="min-h-screen flex flex-col">
      {/* Header */}
      <header className="bg-slate-900 text-white sticky top-0 z-30 shadow-md">
        <div className="max-w-7xl mx-auto px-4 sm:px-6 h-16 flex items-center justify-between gap-4">
          <div className="flex items-center gap-3">
            <div className="w-9 h-9 rounded-lg bg-indigo-500 flex items-center justify-center font-bold text-lg">
              E
            </div>
            <div>
              <h1 className="font-semibold text-base leading-tight">EventShop</h1>
              <p className="text-[11px] text-slate-400">
                Spring Boot • Event Sourcing • Kafka • Redis • Stripe • Prometheus
              </p>
            </div>
          </div>

          <nav className="flex items-center gap-1 bg-slate-800 p-1 rounded-lg">
            <button
              onClick={() => setTab("store")}
              className={`px-3 py-1.5 rounded-md text-sm font-medium flex items-center gap-1.5 transition ${
                tab === "store" ? "bg-indigo-600 text-white" : "text-slate-300 hover:text-white"
              }`}
            >
              <Package className="w-4 h-4" /> Storefront
            </button>
            <button
              onClick={() => setTab("orders")}
              className={`px-3 py-1.5 rounded-md text-sm font-medium flex items-center gap-1.5 transition ${
                tab === "orders" ? "bg-indigo-600 text-white" : "text-slate-300 hover:text-white"
              }`}
            >
              <History className="w-4 h-4" /> Orders &amp; Events
            </button>
            <button
              onClick={() => setTab("payments")}
              className={`px-3 py-1.5 rounded-md text-sm font-medium flex items-center gap-1.5 transition ${
                tab === "payments" ? "bg-indigo-600 text-white" : "text-slate-300 hover:text-white"
              }`}
            >
              <CreditCard className="w-4 h-4" /> Payments
            </button>
            <button
              onClick={() => setTab("observability")}
              className={`px-3 py-1.5 rounded-md text-sm font-medium flex items-center gap-1.5 transition ${
                tab === "observability" ? "bg-indigo-600 text-white" : "text-slate-300 hover:text-white"
              }`}
            >
              <Activity className="w-4 h-4" /> Prometheus
            </button>
          </nav>

          <button
            onClick={() => setCartOpen(true)}
            className="relative flex items-center gap-2 bg-slate-800 hover:bg-slate-700 px-3.5 py-2 rounded-lg text-sm font-medium transition"
          >
            <ShoppingCart className="w-4 h-4 text-indigo-400" />
            <span>Cart</span>
            {cartCount > 0 && (
              <span className="bg-indigo-500 text-white text-xs font-bold px-2 py-0.5 rounded-full">
                {cartCount}
              </span>
            )}
          </button>
        </div>
      </header>

      {/* Toast */}
      {toast && (
        <div className="fixed bottom-5 right-5 z-50 bg-slate-900 text-white px-4 py-3 rounded-lg shadow-xl border border-slate-700 text-sm">
          {toast}
        </div>
      )}

      {/* Main Content */}
      <main className="flex-1 max-w-7xl w-full mx-auto px-4 sm:px-6 py-8">
        {/* STOREFRONT TAB */}
        {tab === "store" && (
          <div>
            <div className="flex flex-wrap items-center justify-between gap-4 mb-6">
              <div className="flex flex-wrap items-center gap-2">
                {categories.map((cat) => (
                  <button
                    key={cat}
                    onClick={() => setCategory(cat)}
                    className={`px-3.5 py-1.5 rounded-full text-sm font-medium transition ${
                      category === cat
                        ? "bg-indigo-600 text-white shadow-sm"
                        : "bg-white text-slate-600 border border-slate-200 hover:bg-slate-50"
                    }`}
                  >
                    {cat}
                  </button>
                ))}
              </div>

              <div className="flex items-center gap-2">
                <div className="relative">
                  <Search className="w-4 h-4 text-slate-400 absolute left-3 top-2.5" />
                  <input
                    value={searchQuery}
                    onChange={(e) => setSearchQuery(e.target.value)}
                    placeholder="Search catalog..."
                    className="pl-9 pr-3 py-2 text-sm bg-white border border-slate-200 rounded-lg focus:outline-none focus:ring-2 focus:ring-indigo-500"
                  />
                </div>
                <button
                  onClick={() => setNewProductOpen(true)}
                  className="flex items-center gap-1.5 bg-indigo-600 hover:bg-indigo-700 text-white px-3.5 py-2 rounded-lg text-sm font-medium transition"
                >
                  <Plus className="w-4 h-4" /> New Product
                </button>
              </div>
            </div>

            {products.length === 0 ? (
              <div className="bg-white border border-slate-200 rounded-xl p-12 text-center text-slate-500">
                <p className="font-medium text-slate-700 mb-1">No products loaded yet</p>
                <p className="text-sm">
                  Make sure the microservices stack is running via{" "}
                  <code className="bg-slate-100 px-1.5 py-0.5 rounded">docker compose up --build</code>
                </p>
              </div>
            ) : (
              <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-6">
                {products.map((p) => (
                  <div
                    key={p.productId}
                    className="bg-white rounded-xl border border-slate-200 overflow-hidden shadow-sm hover:shadow-md transition flex flex-col"
                  >
                    <div className="h-44 bg-slate-100 relative overflow-hidden">
                      {p.imageUrl ? (
                        <img
                          src={p.imageUrl}
                          alt={p.name}
                          className="w-full h-full object-cover"
                        />
                      ) : (
                        <div className="w-full h-full flex items-center justify-center text-slate-400">
                          <Package className="w-10 h-10" />
                        </div>
                      )}
                      <span className="absolute top-2.5 left-2.5 bg-slate-900/80 text-white text-[11px] font-medium px-2 py-0.5 rounded">
                        {p.category}
                      </span>
                      <span className="absolute top-2.5 right-2.5 bg-white/90 text-slate-700 text-[11px] font-mono px-2 py-0.5 rounded">
                        v{p.version}
                      </span>
                    </div>

                    <div className="p-4 flex-1 flex flex-col">
                      <h3 className="font-semibold text-slate-900 text-sm mb-1">{p.name}</h3>
                      <p className="text-xs text-slate-500 line-clamp-2 mb-4 flex-1">
                        {p.description}
                      </p>

                      <div className="flex items-center justify-between mb-3">
                        <span className="text-lg font-bold text-slate-900">
                          ${Number(p.price).toFixed(2)}
                        </span>
                        <span
                          className={`text-xs font-medium px-2 py-0.5 rounded-full ${
                            p.stock > 5
                              ? "bg-emerald-50 text-emerald-700"
                              : p.stock > 0
                              ? "bg-amber-50 text-amber-700"
                              : "bg-rose-50 text-rose-700"
                          }`}
                        >
                          {p.stock > 0 ? `${p.stock} in stock` : "Out of stock"}
                        </span>
                      </div>

                      <div className="flex items-center gap-2">
                        <button
                          disabled={p.stock <= 0}
                          onClick={() => handleAddToCart(p)}
                          className="flex-1 bg-indigo-600 hover:bg-indigo-700 disabled:bg-slate-300 text-white text-xs font-semibold py-2 rounded-lg transition"
                        >
                          Add to Cart
                        </button>
                        <button
                          onClick={() => handleRestock(p)}
                          title="Append StockAdjusted (+5) event"
                          className="px-2.5 py-2 text-xs font-medium bg-slate-100 hover:bg-slate-200 text-slate-700 rounded-lg transition"
                        >
                          +5
                        </button>
                        <button
                          onClick={() => handleInspectProductEvents(p)}
                          title="View Product Event Store"
                          className="p-2 bg-slate-100 hover:bg-slate-200 text-slate-700 rounded-lg transition"
                        >
                          <History className="w-3.5 h-3.5" />
                        </button>
                      </div>
                    </div>
                  </div>
                ))}
              </div>
            )}
          </div>
        )}

        {/* ORDERS & EVENT SOURCING TAB */}
        {tab === "orders" && (
          <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
            <div className="lg:col-span-7 space-y-4">
              <div className="flex items-center justify-between">
                <h2 className="text-lg font-semibold text-slate-900">
                  Orders (CQRS Read Model — H2 + Redis)
                </h2>
                <button
                  onClick={loadOrders}
                  className="flex items-center gap-1.5 text-xs font-medium text-indigo-600 hover:text-indigo-800"
                >
                  <RefreshCw className="w-3.5 h-3.5" /> Refresh
                </button>
              </div>

              {orders.length === 0 ? (
                <div className="bg-white border border-slate-200 rounded-xl p-10 text-center text-slate-500 text-sm">
                  No orders yet. Add products to your Redis cart and pay with a Stripe test card to
                  watch the Event Sourcing Saga run live.
                </div>
              ) : (
                orders.map((o) => {
                  const isSelected = selectedOrderId === o.orderId;
                  return (
                    <div
                      key={o.orderId}
                      onClick={() => {
                        setSelectedOrderId(o.orderId);
                        setReplaySnapshot(null);
                      }}
                      className={`bg-white rounded-xl border p-4 cursor-pointer transition ${
                        isSelected
                          ? "border-indigo-500 ring-2 ring-indigo-100"
                          : "border-slate-200 hover:border-slate-300"
                      }`}
                    >
                      <div className="flex items-center justify-between gap-2 mb-2">
                        <div className="flex items-center gap-2">
                          <span className="font-mono font-semibold text-sm text-slate-900">
                            {o.orderId}
                          </span>
                          <span
                            className={`text-xs font-semibold px-2.5 py-0.5 rounded-full border ${
                              STATUS_BADGE[o.status] || "bg-slate-100 text-slate-700"
                            }`}
                          >
                            {o.status}
                          </span>
                          <span className="text-xs font-mono text-slate-400">v{o.version}</span>
                        </div>
                        <span className="font-bold text-slate-900">
                          ${Number(o.totalAmount).toFixed(2)}
                        </span>
                      </div>

                      <div className="text-xs text-slate-600 mb-3">
                        {o.customerName} ({o.customerEmail}) • Stripe:{" "}
                        <span className="font-mono">{o.paymentMethod}</span>
                        {o.transactionRef && (
                          <>
                            {" "}
                            • Intent: <span className="font-mono text-emerald-700">{o.transactionRef}</span>
                          </>
                        )}
                        {o.trackingNumber && (
                          <>
                            {" "}
                            • Tracking:{" "}
                            <span className="font-mono text-indigo-700">{o.trackingNumber}</span>
                          </>
                        )}
                      </div>

                      {o.cancellationReason && (
                        <div className="text-xs text-rose-700 bg-rose-50 border border-rose-200 rounded-md px-2.5 py-1.5 mb-3">
                          {o.cancellationReason}
                        </div>
                      )}

                      <div className="flex items-center gap-2">
                        {o.status === "CONFIRMED" && (
                          <button
                            onClick={(e) => {
                              e.stopPropagation();
                              handleShip(o.orderId);
                            }}
                            className="flex items-center gap-1 text-xs bg-indigo-600 hover:bg-indigo-700 text-white px-3 py-1.5 rounded-md font-medium"
                          >
                            <Truck className="w-3.5 h-3.5" /> Ship
                          </button>
                        )}
                        {o.status !== "SHIPPED" && o.status !== "CANCELLED" && (
                          <button
                            onClick={(e) => {
                              e.stopPropagation();
                              handleCancel(o.orderId);
                            }}
                            className="flex items-center gap-1 text-xs bg-rose-50 hover:bg-rose-100 text-rose-700 border border-rose-200 px-3 py-1.5 rounded-md font-medium"
                          >
                            <XCircle className="w-3.5 h-3.5" /> Cancel
                          </button>
                        )}
                        <button
                          onClick={(e) => {
                            e.stopPropagation();
                            setSelectedOrderId(o.orderId);
                            handleReplay(o.orderId);
                          }}
                          className="flex items-center gap-1 text-xs bg-slate-100 hover:bg-slate-200 text-slate-700 px-3 py-1.5 rounded-md font-medium ml-auto"
                        >
                          <RotateCcw className="w-3.5 h-3.5" /> Replay Aggregate
                        </button>
                      </div>
                    </div>
                  );
                })
              )}
            </div>

            {/* Event Store Timeline Inspector */}
            <div className="lg:col-span-5">
              <div className="bg-white rounded-xl border border-slate-200 p-5 sticky top-24">
                <h3 className="font-semibold text-slate-900 mb-1 flex items-center gap-2">
                  <Database className="w-4 h-4 text-indigo-600" />
                  H2 Event Store Timeline
                </h3>
                <p className="text-xs text-slate-500 mb-4">
                  Immutable append-only domain events persisted in H2 and streamed over Kafka.
                </p>

                {!selectedOrderId ? (
                  <p className="text-sm text-slate-400 py-8 text-center">
                    Select an order on the left to inspect its event stream.
                  </p>
                ) : (
                  <>
                    {replaySnapshot && (
                      <div className="mb-4 p-3 rounded-lg bg-emerald-50 border border-emerald-200 text-xs">
                        <div className="font-semibold text-emerald-800 mb-1 flex items-center gap-1">
                          <CheckCircle2 className="w-3.5 h-3.5" /> Aggregate Replayed Successfully
                        </div>
                        <pre className="font-mono text-[11px] text-emerald-900 overflow-x-auto">
                          {JSON.stringify(replaySnapshot, null, 2)}
                        </pre>
                      </div>
                    )}

                    <div className="space-y-3 max-h-[520px] overflow-y-auto pr-1">
                      {orderEvents.map((ev) => (
                        <div
                          key={ev.eventId}
                          className="border-l-2 border-indigo-500 pl-3 py-1 bg-slate-50 rounded-r-lg pr-3"
                        >
                          <div className="flex items-center justify-between text-xs mb-1">
                            <span className="font-semibold text-indigo-700">{ev.eventType}</span>
                            <span className="font-mono text-slate-400">v{ev.version}</span>
                          </div>
                          <div className="text-[11px] text-slate-500 flex items-center gap-1 mb-1.5">
                            <Clock className="w-3 h-3" />
                            {new Date(ev.occurredAt).toLocaleTimeString()}
                          </div>
                          <pre className="text-[11px] font-mono bg-white border border-slate-200 rounded p-2 overflow-x-auto text-slate-700">
                            {(() => {
                              try {
                                return JSON.stringify(JSON.parse(ev.payload), null, 2);
                              } catch {
                                return ev.payload;
                              }
                            })()}
                          </pre>
                        </div>
                      ))}
                    </div>
                  </>
                )}
              </div>
            </div>
          </div>
        )}

        {/* STRIPE PAYMENTS TAB */}
        {tab === "payments" && (
          <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
            <div className="lg:col-span-7 space-y-4">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div>
                  <h2 className="text-lg font-semibold text-slate-900 flex items-center gap-2">
                    <CreditCard className="w-5 h-5 text-indigo-600" />
                    Stripe Payments (payment-service:8083)
                  </h2>
                  <p className="text-xs text-slate-500">
                    Mode:{" "}
                    <span className="font-mono font-semibold text-indigo-700">
                      {stripeConfig?.mode || "Checking..."}
                    </span>{" "}
                    • Currency:{" "}
                    <span className="font-mono uppercase">{stripeConfig?.currency || "usd"}</span>
                  </p>
                </div>
                <button
                  onClick={loadPayments}
                  className="flex items-center gap-1.5 text-xs font-medium text-indigo-600 hover:text-indigo-800"
                >
                  <RefreshCw className="w-3.5 h-3.5" /> Refresh
                </button>
              </div>

              {payments.length === 0 ? (
                <div className="bg-white border border-slate-200 rounded-xl p-10 text-center text-slate-500 text-sm">
                  No Stripe payments processed yet. Checkout from the Cart drawer to trigger a
                  Stripe PaymentIntent via Kafka!
                </div>
              ) : (
                payments.map((pay) => {
                  const isSelected = selectedPaymentId === pay.paymentId;
                  return (
                    <div
                      key={pay.paymentId}
                      onClick={() => setSelectedPaymentId(pay.paymentId)}
                      className={`bg-white rounded-xl border p-4 cursor-pointer transition ${
                        isSelected
                          ? "border-indigo-500 ring-2 ring-indigo-100"
                          : "border-slate-200 hover:border-slate-300"
                      }`}
                    >
                      <div className="flex items-center justify-between mb-2">
                        <div className="flex items-center gap-2">
                          <span className="font-mono font-semibold text-sm text-slate-900">
                            {pay.paymentId}
                          </span>
                          <span
                            className={`text-xs font-semibold px-2.5 py-0.5 rounded-full border ${
                              STATUS_BADGE[pay.status] || "bg-slate-100 text-slate-700"
                            }`}
                          >
                            {pay.status}
                          </span>
                        </div>
                        <span className="font-bold text-slate-900">
                          ${Number(pay.amount).toFixed(2)}
                        </span>
                      </div>

                      <div className="text-xs text-slate-600 space-y-1">
                        <div>
                          Order: <span className="font-mono font-medium">{pay.orderId}</span> • Card
                          Token: <span className="font-mono">{pay.paymentMethod}</span>
                        </div>
                        {pay.transactionRef && (
                          <div>
                            Stripe PaymentIntent:{" "}
                            <span className="font-mono text-emerald-700 font-semibold">
                              {pay.transactionRef}
                            </span>
                          </div>
                        )}
                        {pay.failureReason && (
                          <div className="text-rose-700 bg-rose-50 border border-rose-200 rounded px-2 py-1 mt-1">
                            {pay.failureReason}
                          </div>
                        )}
                        <div className="text-[11px] text-slate-400">
                          Processed: {new Date(pay.processedAt).toLocaleString()}
                        </div>
                      </div>
                    </div>
                  );
                })
              )}
            </div>

            <div className="lg:col-span-5">
              <div className="bg-white rounded-xl border border-slate-200 p-5 sticky top-24">
                <h3 className="font-semibold text-slate-900 mb-1 flex items-center gap-2">
                  <Database className="w-4 h-4 text-indigo-600" />
                  Payment Event Store (H2)
                </h3>
                <p className="text-xs text-slate-500 mb-4">
                  Immutable Stripe payment events persisted in <code>payment_event_store</code>.
                </p>

                {!selectedPaymentId ? (
                  <p className="text-sm text-slate-400 py-8 text-center">
                    Click a payment on the left to inspect its Payment Event Store record.
                  </p>
                ) : (
                  <div className="space-y-3 max-h-[520px] overflow-y-auto">
                    {paymentEvents.map((ev) => (
                      <div
                        key={ev.eventId}
                        className="border-l-2 border-emerald-500 pl-3 py-1 bg-slate-50 rounded-r-lg pr-3"
                      >
                        <div className="flex items-center justify-between text-xs mb-1">
                          <span className="font-semibold text-emerald-700">{ev.eventType}</span>
                          <span className="font-mono text-slate-400">v{ev.version}</span>
                        </div>
                        <pre className="text-[11px] font-mono bg-white border border-slate-200 rounded p-2 overflow-x-auto text-slate-700">
                          {(() => {
                            try {
                              return JSON.stringify(JSON.parse(ev.payload), null, 2);
                            } catch {
                              return ev.payload;
                            }
                          })()}
                        </pre>
                      </div>
                    ))}
                  </div>
                )}
              </div>
            </div>
          </div>
        )}

        {/* OBSERVABILITY & PROMETHEUS TAB */}
        {tab === "observability" && (
          <div className="space-y-6">
            <div className="flex flex-wrap items-center justify-between gap-4">
              <div>
                <h2 className="text-lg font-semibold text-slate-900">
                  Observability &amp; Prometheus Metrics
                </h2>
                <p className="text-xs text-slate-500">
                  Live health checks and custom Micrometer counters scraped by Prometheus.
                </p>
              </div>
              <div className="flex items-center gap-2">
                <a
                  href={obs?.prometheusUrl || "http://localhost:9090/query"}
                  target="_blank"
                  rel="noreferrer"
                  className="flex items-center gap-1.5 text-xs font-medium bg-orange-500 hover:bg-orange-600 text-white px-3.5 py-2 rounded-lg"
                >
                  Open Prometheus UI <ExternalLink className="w-3.5 h-3.5" />
                </a>
                <button
                  onClick={loadObs}
                  className="flex items-center gap-1.5 text-xs font-medium bg-white border border-slate-200 hover:bg-slate-50 px-3 py-2 rounded-lg"
                >
                  <RefreshCw className="w-3.5 h-3.5" /> Refresh
                </button>
              </div>
            </div>

            {/* Service Health Grid */}
            <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-5 gap-4">
              <div className="bg-white rounded-xl border border-slate-200 p-4">
                <div className="flex items-center justify-between mb-2">
                  <span className="text-xs font-semibold text-slate-700">Prometheus</span>
                  <span
                    className={`w-2.5 h-2.5 rounded-full ${
                      obs?.prometheusReachable ? "bg-emerald-500" : "bg-rose-500"
                    }`}
                  />
                </div>
                <div className="text-xs font-mono text-slate-500">localhost:9090</div>
                <div className="mt-2 text-xs font-medium text-slate-600">
                  {obs?.prometheusReachable ? "UP & Reachable" : "Not Reachable"}
                </div>
              </div>

              {(obs?.services || []).map((svc) => (
                <div key={svc.name} className="bg-white rounded-xl border border-slate-200 p-4">
                  <div className="flex items-center justify-between mb-2">
                    <span className="text-xs font-semibold text-slate-700">{svc.name}</span>
                    <span
                      className={`w-2.5 h-2.5 rounded-full ${
                        svc.status === "UP" ? "bg-emerald-500" : "bg-rose-500"
                      }`}
                    />
                  </div>
                  <div className="text-xs font-mono text-slate-500">localhost:{svc.port}</div>
                  <div className="mt-2 flex flex-wrap items-center gap-2 text-[11px]">
                    <a
                      href={`http://localhost:${svc.port}/swagger-ui.html`}
                      target="_blank"
                      rel="noreferrer"
                      className="text-emerald-600 font-medium hover:underline"
                    >
                      /swagger
                    </a>
                    <a
                      href={`http://localhost:${svc.port}/actuator/prometheus`}
                      target="_blank"
                      rel="noreferrer"
                      className="text-indigo-600 hover:underline"
                    >
                      /prometheus
                    </a>
                    {svc.name !== "api-gateway" && (
                      <a
                        href={`http://localhost:${svc.port}/h2-console`}
                        target="_blank"
                        rel="noreferrer"
                        className="text-slate-600 hover:underline"
                      >
                        /h2-console
                      </a>
                    )}
                  </div>
                </div>
              ))}
            </div>

            {/* Business Metrics from Prometheus */}
            <div className="grid grid-cols-2 sm:grid-cols-4 lg:grid-cols-7 gap-3">
              {[
                { label: "Events Appended", val: obs?.metrics.eventsAppended },
                { label: "Orders Created", val: obs?.metrics.ordersCreated },
                { label: "Orders Confirmed", val: obs?.metrics.ordersConfirmed },
                { label: "Orders Cancelled", val: obs?.metrics.ordersCancelled },
                { label: "Stock Reserved", val: obs?.metrics.stockReserved },
                { label: "Payments Paid", val: obs?.metrics.paymentsProcessed },
                { label: "Redis Cache Hits", val: obs?.metrics.redisCacheHits },
              ].map((m) => (
                <div key={m.label} className="bg-white rounded-xl border border-slate-200 p-4">
                  <div className="text-[11px] text-slate-500 mb-1">{m.label}</div>
                  <div className="text-2xl font-bold text-slate-900">
                    {m.val !== null && m.val !== undefined ? m.val : "—"}
                  </div>
                </div>
              ))}
            </div>

            {/* PromQL Console */}
            <div className="bg-white rounded-xl border border-slate-200 p-5">
              <h3 className="font-semibold text-sm text-slate-900 mb-3">
                Run PromQL Query (via http://localhost:9090/api/v1/query)
              </h3>
              <form onSubmit={handleRunProm} className="flex gap-2 mb-3">
                <input
                  value={promExpr}
                  onChange={(e) => setPromExpr(e.target.value)}
                  className="flex-1 font-mono text-xs border border-slate-200 rounded-lg px-3 py-2 focus:outline-none focus:ring-2 focus:ring-indigo-500"
                  placeholder="e.g. ecommerce_events_appended_total or http_server_requests_seconds_count"
                />
                <button
                  type="submit"
                  className="bg-indigo-600 hover:bg-indigo-700 text-white text-xs font-semibold px-4 py-2 rounded-lg"
                >
                  Execute
                </button>
              </form>
              {promResult && (
                <pre className="bg-slate-900 text-emerald-300 text-xs font-mono p-4 rounded-lg overflow-x-auto max-h-72">
                  {promResult}
                </pre>
              )}
            </div>
          </div>
        )}
      </main>

      {/* CART & STRIPE CHECKOUT DRAWER */}
      {cartOpen && (
        <div className="fixed inset-0 z-40 flex justify-end bg-black/40">
          <div className="bg-white w-full max-w-md h-full flex flex-col shadow-2xl">
            <div className="px-5 py-4 border-b border-slate-200 flex items-center justify-between">
              <div>
                <h2 className="font-semibold text-slate-900">Redis Cart &amp; Stripe Checkout</h2>
                <p className="text-[11px] font-mono text-slate-400">key: cart:{sessionId}</p>
              </div>
              <button
                onClick={() => setCartOpen(false)}
                className="text-slate-400 hover:text-slate-700 text-sm font-medium"
              >
                Close
              </button>
            </div>

            <div className="flex-1 overflow-y-auto p-5 space-y-4">
              {cart.length === 0 ? (
                <p className="text-sm text-slate-500 text-center py-10">Your Redis cart is empty.</p>
              ) : (
                <>
                  <div className="space-y-2.5">
                    {cart.map((item) => (
                      <div
                        key={item.productId}
                        className="flex items-center justify-between bg-slate-50 border border-slate-200 rounded-lg p-3"
                      >
                        <div>
                          <div className="text-sm font-medium text-slate-900">{item.productName}</div>
                          <div className="text-xs text-slate-500">
                            Qty: {item.quantity} × ${Number(item.unitPrice).toFixed(2)}
                          </div>
                        </div>
                        <div className="flex items-center gap-3">
                          <span className="font-semibold text-sm">
                            ${(item.quantity * item.unitPrice).toFixed(2)}
                          </span>
                          <button
                            onClick={() => handleRemoveFromCart(item.productId)}
                            className="text-rose-500 hover:text-rose-700"
                          >
                            <Trash2 className="w-4 h-4" />
                          </button>
                        </div>
                      </div>
                    ))}
                  </div>

                  <div className="border-t border-slate-200 pt-3 flex items-center justify-between font-bold text-base">
                    <span>Total Due</span>
                    <span>${cartTotal.toFixed(2)}</span>
                  </div>

                  <form onSubmit={handlePlaceOrder} className="space-y-3 pt-1">
                    <div>
                      <label className="block text-xs font-medium text-slate-700 mb-1">
                        Customer Name
                      </label>
                      <input
                        required
                        value={customerName}
                        onChange={(e) => setCustomerName(e.target.value)}
                        className="w-full border border-slate-200 rounded-lg px-3 py-2 text-sm"
                      />
                    </div>
                    <div className="grid grid-cols-2 gap-2">
                      <div>
                        <label className="block text-xs font-medium text-slate-700 mb-1">Email</label>
                        <input
                          required
                          type="email"
                          value={customerEmail}
                          onChange={(e) => setCustomerEmail(e.target.value)}
                          className="w-full border border-slate-200 rounded-lg px-3 py-2 text-sm"
                        />
                      </div>
                      <div>
                        <label className="block text-xs font-medium text-slate-700 mb-1">
                          Shipping Address
                        </label>
                        <input
                          required
                          value={shippingAddress}
                          onChange={(e) => setShippingAddress(e.target.value)}
                          className="w-full border border-slate-200 rounded-lg px-3 py-2 text-sm"
                        />
                      </div>
                    </div>

                    {/* Stripe Card Section */}
                    <div className="bg-slate-50 border border-slate-200 rounded-xl p-3.5 space-y-3">
                      <div className="flex items-center justify-between">
                        <span className="text-xs font-semibold text-slate-800 flex items-center gap-1.5">
                          <CreditCard className="w-4 h-4 text-indigo-600" />
                          Stripe Card Details
                        </span>
                        <span className="text-[10px] font-mono px-2 py-0.5 rounded-full bg-indigo-100 text-indigo-700">
                          {stripeConfig?.mode === "STRIPE_API" ? "Stripe Test API" : "Stripe Sandbox"}
                        </span>
                      </div>

                      <div>
                        <label className="block text-[11px] font-medium text-slate-600 mb-1">
                          Quick-Fill Stripe Test Card
                        </label>
                        <select
                          value={paymentMethod}
                          onChange={(e) => handleSelectPreset(e.target.value)}
                          className="w-full border border-slate-200 rounded-lg px-2.5 py-1.5 text-xs bg-white"
                        >
                          {STRIPE_TEST_CARDS.map((c) => (
                            <option key={c.token} value={c.token}>
                              {c.label} — {c.number}
                            </option>
                          ))}
                        </select>
                      </div>

                      <div>
                        <label className="block text-[11px] font-medium text-slate-600 mb-1">
                          Card Number
                        </label>
                        <input
                          required
                          value={cardNumber}
                          onChange={(e) => setCardNumber(e.target.value)}
                          placeholder="4242 4242 4242 4242"
                          className="w-full font-mono border border-slate-200 rounded-lg px-3 py-2 text-sm bg-white"
                        />
                      </div>

                      <div className="grid grid-cols-2 gap-2">
                        <div>
                          <label className="block text-[11px] font-medium text-slate-600 mb-1">
                            Expiry (MM/YY)
                          </label>
                          <input
                            required
                            value={cardExpiry}
                            onChange={(e) => setCardExpiry(e.target.value)}
                            placeholder="12/30"
                            className="w-full font-mono border border-slate-200 rounded-lg px-3 py-2 text-sm bg-white"
                          />
                        </div>
                        <div>
                          <label className="block text-[11px] font-medium text-slate-600 mb-1">
                            CVC
                          </label>
                          <input
                            required
                            value={cardCvc}
                            onChange={(e) => setCardCvc(e.target.value)}
                            placeholder="123"
                            className="w-full font-mono border border-slate-200 rounded-lg px-3 py-2 text-sm bg-white"
                          />
                        </div>
                      </div>
                    </div>

                    <button
                      type="submit"
                      disabled={placingOrder}
                      className="w-full bg-indigo-600 hover:bg-indigo-700 disabled:bg-slate-400 text-white font-semibold py-2.5 rounded-lg text-sm transition flex items-center justify-center gap-2"
                    >
                      <ShieldCheck className="w-4 h-4" />
                      {placingOrder ? "Initiating Stripe Payment..." : `Pay $${cartTotal.toFixed(2)} with Stripe`}
                    </button>
                  </form>
                </>
              )}
            </div>
          </div>
        </div>
      )}

      {/* LIVE STRIPE PAYMENT PROCESSING MODAL */}
      {processingModal && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/50 p-4">
          <div className="bg-white rounded-2xl max-w-md w-full p-6 shadow-2xl space-y-5">
            <div className="flex items-center justify-between">
              <div>
                <h2 className="font-bold text-slate-900 text-lg">Stripe Payment Processing</h2>
                <p className="text-xs font-mono text-slate-500">
                  Order {processingModal.orderId} • ${processingModal.amount.toFixed(2)}
                </p>
              </div>
              {!processingModal.settled ? (
                <Loader2 className="w-6 h-6 text-indigo-600 animate-spin" />
              ) : modalOrderStatus === "CONFIRMED" || modalOrderStatus === "SHIPPED" ? (
                <CheckCircle2 className="w-7 h-7 text-emerald-500" />
              ) : (
                <AlertCircle className="w-7 h-7 text-rose-500" />
              )}
            </div>

            {/* 3-Step Live Kafka + Stripe Saga Progress */}
            <div className="space-y-3 text-sm">
              <div className="flex items-center gap-3 p-3 rounded-lg bg-slate-50 border border-slate-200">
                <CheckCircle2 className="w-5 h-5 text-emerald-500 shrink-0" />
                <div className="flex-1">
                  <div className="font-medium text-slate-900">1. Order Created</div>
                  <div className="text-xs text-slate-500">
                    Appended <code>OrderCreated</code> to H2 &amp; Kafka
                  </div>
                </div>
              </div>

              <div className="flex items-center gap-3 p-3 rounded-lg bg-slate-50 border border-slate-200">
                {step2Done ? (
                  <CheckCircle2 className="w-5 h-5 text-emerald-500 shrink-0" />
                ) : step2Failed ? (
                  <XCircle className="w-5 h-5 text-rose-500 shrink-0" />
                ) : (
                  <Loader2 className="w-5 h-5 text-indigo-500 animate-spin shrink-0" />
                )}
                <div className="flex-1">
                  <div className="font-medium text-slate-900">2. Inventory Reserved</div>
                  <div className="text-xs text-slate-500">
                    {step2Done
                      ? "product-service reserved stock via Kafka"
                      : step2Failed
                      ? processingModal.order?.cancellationReason || "Insufficient stock"
                      : "Waiting for product-service..."}
                  </div>
                </div>
              </div>

              <div className="flex items-center gap-3 p-3 rounded-lg bg-slate-50 border border-slate-200">
                {step3Done ? (
                  <CheckCircle2 className="w-5 h-5 text-emerald-500 shrink-0" />
                ) : step3Failed ? (
                  <XCircle className="w-5 h-5 text-rose-500 shrink-0" />
                ) : step2Failed ? (
                  <Clock className="w-5 h-5 text-slate-400 shrink-0" />
                ) : (
                  <Loader2 className="w-5 h-5 text-indigo-500 animate-spin shrink-0" />
                )}
                <div className="flex-1">
                  <div className="font-medium text-slate-900">3. Stripe PaymentIntent</div>
                  <div className="text-xs text-slate-500">
                    {step3Done ? (
                      <>
                        Charged • Intent:{" "}
                        <span className="font-mono text-emerald-700 font-semibold">
                          {processingModal.payment?.transactionRef}
                        </span>
                      </>
                    ) : step3Failed ? (
                      <span className="text-rose-600 font-medium">
                        {processingModal.payment?.failureReason || "Card declined"}
                      </span>
                    ) : step2Failed ? (
                      "Skipped (stock reservation failed)"
                    ) : (
                      `Charging card •••• ${processingModal.cardNumber.slice(-4)}...`
                    )}
                  </div>
                </div>
              </div>
            </div>

            {processingModal.settled && (
              <div
                className={`p-3.5 rounded-xl border text-xs ${
                  modalOrderStatus === "CONFIRMED"
                    ? "bg-emerald-50 border-emerald-200 text-emerald-900"
                    : "bg-rose-50 border-rose-200 text-rose-900"
                }`}
              >
                {modalOrderStatus === "CONFIRMED" ? (
                  <>
                    <div className="font-semibold mb-0.5">Payment Succeeded &amp; Order Confirmed!</div>
                    <div>
                      Payment ID:{" "}
                      <span className="font-mono">{processingModal.payment?.paymentId}</span>
                    </div>
                  </>
                ) : (
                  <>
                    <div className="font-semibold mb-0.5">
                      Order Cancelled — Kafka Saga Rolled Back Stock
                    </div>
                    <div>{processingModal.order?.cancellationReason}</div>
                  </>
                )}
              </div>
            )}

            <div className="flex items-center gap-2 pt-1">
              <button
                onClick={() => {
                  const oid = processingModal.orderId;
                  setProcessingModal(null);
                  setSelectedOrderId(oid);
                  setTab("orders");
                }}
                className="flex-1 bg-indigo-600 hover:bg-indigo-700 text-white text-xs font-semibold py-2.5 rounded-lg"
              >
                Inspect Order Events
              </button>
              <button
                onClick={() => {
                  const pid = processingModal.payment?.paymentId || null;
                  setProcessingModal(null);
                  if (pid) setSelectedPaymentId(pid);
                  setTab("payments");
                }}
                className="flex-1 bg-slate-100 hover:bg-slate-200 text-slate-800 text-xs font-semibold py-2.5 rounded-lg"
              >
                View Payments Tab
              </button>
            </div>
          </div>
        </div>
      )}

      {/* NEW PRODUCT MODAL */}
      {newProductOpen && (
        <div className="fixed inset-0 z-40 flex items-center justify-center bg-black/40 p-4">
          <div className="bg-white rounded-xl max-w-md w-full p-6 shadow-2xl">
            <h2 className="font-semibold text-lg mb-4">Create Product (Event Sourced)</h2>
            <form onSubmit={handleCreateProduct} className="space-y-3">
              <input
                required
                placeholder="Product Name"
                value={npName}
                onChange={(e) => setNpName(e.target.value)}
                className="w-full border border-slate-200 rounded-lg px-3 py-2 text-sm"
              />
              <textarea
                placeholder="Description"
                value={npDesc}
                onChange={(e) => setNpDesc(e.target.value)}
                className="w-full border border-slate-200 rounded-lg px-3 py-2 text-sm"
              />
              <div className="grid grid-cols-3 gap-2">
                <select
                  value={npCategory}
                  onChange={(e) => setNpCategory(e.target.value)}
                  className="border border-slate-200 rounded-lg px-2 py-2 text-sm bg-white"
                >
                  {categories.filter((c) => c !== "All").map((c) => (
                    <option key={c} value={c}>
                      {c}
                    </option>
                  ))}
                </select>
                <input
                  required
                  type="number"
                  step="0.01"
                  placeholder="Price"
                  value={npPrice}
                  onChange={(e) => setNpPrice(e.target.value)}
                  className="border border-slate-200 rounded-lg px-3 py-2 text-sm"
                />
                <input
                  required
                  type="number"
                  placeholder="Stock"
                  value={npStock}
                  onChange={(e) => setNpStock(e.target.value)}
                  className="border border-slate-200 rounded-lg px-3 py-2 text-sm"
                />
              </div>
              <div className="flex justify-end gap-2 pt-2">
                <button
                  type="button"
                  onClick={() => setNewProductOpen(false)}
                  className="px-4 py-2 text-sm text-slate-600 hover:bg-slate-100 rounded-lg"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  className="px-4 py-2 text-sm font-semibold bg-indigo-600 text-white rounded-lg hover:bg-indigo-700"
                >
                  Create
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* PRODUCT EVENTS MODAL */}
      {selectedProductEvents && (
        <div className="fixed inset-0 z-40 flex items-center justify-center bg-black/40 p-4">
          <div className="bg-white rounded-xl max-w-lg w-full p-6 shadow-2xl max-h-[80vh] flex flex-col">
            <div className="flex items-center justify-between mb-3">
              <div>
                <h2 className="font-semibold text-base">
                  Event Store: {selectedProductEvents.product.name}
                </h2>
                <p className="text-xs font-mono text-slate-400">
                  {selectedProductEvents.product.productId}
                </p>
              </div>
              <button
                onClick={() => setSelectedProductEvents(null)}
                className="text-xs text-slate-500 hover:text-slate-800"
              >
                Close
              </button>
            </div>
            <div className="overflow-y-auto space-y-2.5 flex-1">
              {selectedProductEvents.events.map((ev) => (
                <div key={ev.eventId} className="bg-slate-50 border border-slate-200 rounded-lg p-3">
                  <div className="flex items-center justify-between text-xs mb-1">
                    <span className="font-semibold text-indigo-700">{ev.eventType}</span>
                    <span className="font-mono text-slate-400">v{ev.version}</span>
                  </div>
                  <pre className="text-[11px] font-mono text-slate-700 overflow-x-auto">
                    {ev.payload}
                  </pre>
                </div>
              ))}
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
