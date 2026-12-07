import { NextRequest, NextResponse } from "next/server";

export const dynamic = "force-dynamic";

function getGatewayBaseUrl(): string {
  if (process.env.API_GATEWAY_URL) {
    return process.env.API_GATEWAY_URL.replace(/\/+$/, "");
  }
  const host = process.env.API_GATEWAY_HOST || "localhost";
  const port = process.env.API_GATEWAY_PORT || "8080";
  return `http://${host}:${port}`;
}

async function proxyRequest(
  req: NextRequest,
  context: { params: Promise<{ path: string[] }> }
) {
  const { path } = await context.params;
  const targetUrl = `${getGatewayBaseUrl()}/${path.join("/")}${req.nextUrl.search}`;

  const forwardHeaders = new Headers();
  req.headers.forEach((value, key) => {
    const lower = key.toLowerCase();
    if (lower !== "host" && lower !== "connection" && lower !== "content-length") {
      forwardHeaders.set(key, value);
    }
  });

  const hasBody = req.method !== "GET" && req.method !== "HEAD";
  const body = hasBody ? await req.arrayBuffer() : undefined;

  try {
    const upstream = await fetch(targetUrl, {
      method: req.method,
      headers: forwardHeaders,
      body: hasBody && body && body.byteLength > 0 ? body : undefined,
      cache: "no-store",
    });

    const responseHeaders = new Headers();
    upstream.headers.forEach((value, key) => {
      const lower = key.toLowerCase();
      if (
        lower !== "content-encoding" &&
        lower !== "content-length" &&
        lower !== "transfer-encoding" &&
        lower !== "connection"
      ) {
        responseHeaders.set(key, value);
      }
    });

    if (upstream.status === 204 || upstream.status === 304) {
      return new NextResponse(null, { status: upstream.status, headers: responseHeaders });
    }

    const resBody = await upstream.arrayBuffer();
    return new NextResponse(resBody, {
      status: upstream.status,
      headers: responseHeaders,
    });
  } catch (err: unknown) {
    const message = err instanceof Error ? err.message : "API Gateway unreachable";
    return NextResponse.json({ error: message }, { status: 502 });
  }
}

export const GET = proxyRequest;
export const POST = proxyRequest;
export const PUT = proxyRequest;
export const PATCH = proxyRequest;
export const DELETE = proxyRequest;
export const OPTIONS = proxyRequest;
