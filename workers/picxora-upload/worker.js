const WORKER_NAME = "Picxora Media Upload Worker";

function corsHeaders() {
  return {
    "Access-Control-Allow-Origin": "*",
    "Access-Control-Allow-Methods": "GET, HEAD, POST, OPTIONS",
    "Access-Control-Allow-Headers": "Content-Type, Authorization, Range",
    "Access-Control-Expose-Headers": "Content-Length, Content-Range, Accept-Ranges"
  };
}

function jsonResponse(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "Content-Type": "application/json",
      ...corsHeaders(),
      "Cache-Control": "no-store"
    }
  });
}

function sanitizeFileKey(rawName) {
  const clean = String(rawName || `picxora-${Date.now()}`)
    .replace(/^\/+/, "")
    .replace(/[^a-zA-Z0-9._\/-]/g, "_");
  return clean || `picxora-${Date.now()}`;
}

function publicUrlFor(url, env, key) {
  const customBase = (env?.R2_PUBLIC_BASE || "").trim().replace(/\/+$/, "");
  if (customBase) return `${customBase}/${key}`;
  return `${url.origin}/media/${encodeURIComponent(key)}`;
}

async function handleUpload(request, env, url) {
  if (!env.MEDIA_BUCKET) {
    return jsonResponse({ error: "MEDIA_BUCKET R2 binding not configured" }, 500);
  }
  const contentType = request.headers.get("content-type") || "";
  if (!contentType.includes("multipart/form-data")) {
    return jsonResponse({ error: "Expected multipart/form-data" }, 400);
  }

  const form = await request.formData();
  const file = form.get("file");
  if (!file || typeof file.stream !== "function") {
    return jsonResponse({ error: "Missing file field" }, 400);
  }

  const key = sanitizeFileKey(form.get("name") || file.name || `media-${Date.now()}`);
  await env.MEDIA_BUCKET.put(key, file.stream(), {
    httpMetadata: {
      contentType: file.type || "application/octet-stream",
      cacheControl: "public, max-age=31536000, immutable"
    }
  });

  return jsonResponse({
    ok: true,
    worker: WORKER_NAME,
    name: key,
    size: file.size || 0,
    contentType: file.type || "application/octet-stream",
    url: publicUrlFor(url, env, key)
  });
}

async function handleServeMedia(request, env, rawKey) {
  if (!env.MEDIA_BUCKET) {
    return new Response("MEDIA_BUCKET not bound", { status: 500, headers: corsHeaders() });
  }
  const key = decodeURIComponent(rawKey);
  if (!key) return new Response("Not found", { status: 404, headers: corsHeaders() });

  const hasRange = request.headers.has("range");
  const obj = hasRange
    ? await env.MEDIA_BUCKET.get(key, { range: request.headers })
    : await env.MEDIA_BUCKET.get(key);

  if (!obj) {
    return new Response("Not found", { status: 404, headers: corsHeaders() });
  }

  const headers = new Headers(corsHeaders());
  obj.writeHttpMetadata(headers);
  headers.set("etag", obj.httpEtag);
  headers.set("Accept-Ranges", "bytes");
  if (!headers.has("Cache-Control")) {
    headers.set("Cache-Control", "public, max-age=31536000, immutable");
  }

  let status = 200;
  if (hasRange && obj.range && typeof obj.range.offset === "number") {
    const start = obj.range.offset;
    const len = typeof obj.range.length === "number" ? obj.range.length : (obj.size - start);
    headers.set("Content-Range", `bytes ${start}-${start + len - 1}/${obj.size}`);
    headers.set("Content-Length", String(len));
    status = 206;
  } else {
    headers.set("Content-Length", String(obj.size));
  }

  return new Response(request.method === "HEAD" ? null : obj.body, { status, headers });
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);

    if (request.method === "OPTIONS") {
      return new Response(null, { headers: corsHeaders() });
    }

    if (url.pathname === "/health" && (request.method === "GET" || request.method === "HEAD")) {
      return jsonResponse({
        ok: true,
        service: WORKER_NAME,
        projectId: env?.FIREBASE_PROJECT_ID || "picxora-app",
        bucketBound: !!env.MEDIA_BUCKET
      });
    }

    if ((url.pathname === "/" || url.pathname === "/upload") && request.method === "POST") {
      return handleUpload(request, env, url);
    }

    if (url.pathname === "/" && (request.method === "GET" || request.method === "HEAD")) {
      return jsonResponse({
        ok: true,
        service: WORKER_NAME,
        bucket: "picxora-media",
        endpoints: {
          upload: "POST / or POST /upload (multipart file + name)",
          media: "GET /media/<key>",
          health: "GET /health"
        }
      });
    }

    if (url.pathname.startsWith("/media/") && (request.method === "GET" || request.method === "HEAD")) {
      return handleServeMedia(request, env, url.pathname.slice("/media/".length));
    }

    if ((request.method === "GET" || request.method === "HEAD") && url.pathname.length > 1) {
      return handleServeMedia(request, env, url.pathname.slice(1));
    }

    return jsonResponse({ error: "Not found" }, 404);
  }
};
