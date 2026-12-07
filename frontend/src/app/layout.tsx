import type { Metadata } from "next";
import "./globals.css";

export const metadata: Metadata = {
  title: "EventShop — Event-Sourced E-Commerce Microservices",
  description: "Spring Boot Microservices with Event Sourcing, Kafka, Redis, H2, Prometheus, and Next.js",
};

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="en">
      <body className="antialiased min-h-screen">{children}</body>
    </html>
  );
}
