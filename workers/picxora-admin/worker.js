const DEFAULT_FIREBASE_PROJECT_ID = "picxora-app";
const DEFAULT_ADMIN_UID = "wIiUxlQktvdFex144egUlcPOBef1";
const DEFAULT_ADMIN_EMAIL = "picxorasupport@gmail.com";
const WORKER_DISPLAY_NAME = "Picxora Admin Panel";

const FIREBASE_WEB_CONFIG = {
  apiKey: "AIzaSyDhbWUNzDvifV1rEbXsolIU0ZfWntstZRk",
  authDomain: "picxora-app.firebaseapp.com",
  projectId: "picxora-app",
  storageBucket: "picxora-app.firebasestorage.app",
  messagingSenderId: "624510524825",
  appId: "1:624510524825:android:45e8b7d7a84ba85fd60708"
};

let jwkCache = { expiresAt: 0, keys: [] };

function base64UrlToUint8Array(str) {
  const pad = "=".repeat((4 - (str.length % 4)) % 4);
  const b64 = (str + pad).replace(/-/g, "+").replace(/_/g, "/");
  const bin = atob(b64);
  const bytes = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
  return bytes;
}

function decodeJwtPart(part) {
  const bytes = base64UrlToUint8Array(part);
  return JSON.parse(new TextDecoder().decode(bytes));
}

async function getFirebaseJwks() {
  const now = Date.now();
  if (jwkCache.keys.length && now < jwkCache.expiresAt) return jwkCache.keys;
  const res = await fetch(
    "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com"
  );
  if (!res.ok) throw new Error("Failed to fetch Firebase public JWKs");
  const cacheControl = res.headers.get("cache-control") || "";
  const maxAgeMatch = cacheControl.match(/max-age=(\d+)/i);
  const maxAgeMs = maxAgeMatch ? Number(maxAgeMatch[1]) * 1000 : 300000;
  const data = await res.json();
  jwkCache = { expiresAt: now + maxAgeMs, keys: data.keys || [] };
  return jwkCache.keys;
}

async function verifyFirebaseAdminRequest(request, env) {
  const projectId = (env?.FIREBASE_PROJECT_ID || DEFAULT_FIREBASE_PROJECT_ID).trim();
  const adminEmail = (env?.ADMIN_EMAIL || DEFAULT_ADMIN_EMAIL).trim().toLowerCase();
  const adminUid = (env?.ADMIN_UID || DEFAULT_ADMIN_UID).trim();

  const authHeader = request.headers.get("Authorization") || "";
  const token = authHeader.startsWith("Bearer ") ? authHeader.slice(7).trim() : "";
  if (!token) throw new Error("Missing Bearer token");

  const parts = token.split(".");
  if (parts.length !== 3) throw new Error("Invalid JWT format");
  const header = decodeJwtPart(parts[0]);
  const payload = decodeJwtPart(parts[1]);

  if (header.alg !== "RS256" || !header.kid) throw new Error("Unsupported JWT algorithm");
  const nowSec = Math.floor(Date.now() / 1000);
  if (!payload.exp || payload.exp <= nowSec) throw new Error("Token expired");
  if (payload.aud !== projectId) throw new Error("Invalid token audience");
  if (payload.iss !== `https://securetoken.google.com/${projectId}`) {
    throw new Error("Invalid token issuer");
  }

  const keys = await getFirebaseJwks();
  const jwk = keys.find(k => k.kid === header.kid);
  if (!jwk) throw new Error("Signing key not found");

  const cryptoKey = await crypto.subtle.importKey(
    "jwk",
    jwk,
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["verify"]
  );
  const signingInput = new TextEncoder().encode(`${parts[0]}.${parts[1]}`);
  const signature = base64UrlToUint8Array(parts[2]);
  const valid = await crypto.subtle.verify("RSASSA-PKCS1-v1_5", cryptoKey, signature, signingInput);
  if (!valid) throw new Error("Invalid token signature");

  const email = (payload.email || "").toLowerCase();
  const uid = payload.user_id || payload.sub || "";
  if (uid !== adminUid && email !== adminEmail) {
    throw new Error("Admin privileges required");
  }
  return { uid, email };
}

function corsHeaders() {
  return {
    "Access-Control-Allow-Origin": "*",
    "Access-Control-Allow-Methods": "GET, HEAD, POST, DELETE, OPTIONS",
    "Access-Control-Allow-Headers": "Content-Type, Authorization"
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

function publicMediaUrl(requestUrl, env, key) {
  const configuredBase = (env?.R2_PUBLIC_BASE || "https://picxora-upload.dangerking0d.workers.dev/media").trim().replace(/\/+$/, "");
  if (configuredBase) return `${configuredBase}/${encodeURIComponent(key)}`;
  return `${requestUrl.origin}/media/${encodeURIComponent(key)}`;
}

function sanitizeFileKey(rawName) {
  const clean = String(rawName || `picxora-${Date.now()}`)
    .replace(/^\/+/, "")
    .replace(/[^a-zA-Z0-9._\/-]/g, "_");
  return clean || `picxora-${Date.now()}`;
}

function renderAdminHtml(origin, env) {
  const cfgJson = JSON.stringify(FIREBASE_WEB_CONFIG);
  const adminEmail = env?.ADMIN_EMAIL || DEFAULT_ADMIN_EMAIL;
  const adminUid = env?.ADMIN_UID || DEFAULT_ADMIN_UID;
  const workerTitle = env?.WORKER_DISPLAY_NAME || WORKER_DISPLAY_NAME;
  const r2Base = (env?.R2_PUBLIC_BASE || "https://picxora-upload.dangerking0d.workers.dev/media").replace(/\/+$/, "");

  return `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width,initial-scale=1">
  <title>${workerTitle}</title>
  <style>
    :root {
      --bg: #08090f;
      --card: #121522;
      --card2: #181c2e;
      --line: #272f46;
      --txt: #f5f6fa;
      --muted: #98a2b8;
      --pink: #e1306c;
      --purple: #833ab4;
      --orange: #fd1d1d;
      --blue: #3b82f6;
      --gold: #f5c542;
      --red: #ef4444;
    }
    * { box-sizing: border-box; }
    body { margin: 0; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; background: var(--bg); color: var(--txt); }
    .brand-bar { height: 4px; background: linear-gradient(90deg, #833ab4 0%, #e1306c 50%, #fcaf45 100%); }
    header { position: sticky; top: 0; z-index: 20; background: rgba(8,9,15,0.92); backdrop-filter: blur(12px); border-bottom: 1px solid var(--line); }
    .hdr-inner { max-width: 1180px; margin: 0 auto; padding: 12px 16px; display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; }
    .brand { display: flex; align-items: center; gap: 10px; font-weight: 800; font-size: 17px; }
    .badge-pill { font-size: 11px; padding: 3px 9px; border-radius: 999px; background: rgba(225,48,108,0.16); color: #f9a8d4; border: 1px solid rgba(225,48,108,0.45); font-weight: 700; }
    main { max-width: 1180px; margin: 0 auto; padding: 18px 16px 60px; }
    .auth-box { max-width: 420px; margin: 48px auto; background: var(--card); border: 1px solid var(--line); border-radius: 16px; padding: 24px; }
    .field { width: 100%; background: var(--card2); color: var(--txt); border: 1px solid var(--line); border-radius: 10px; padding: 10px 12px; font-size: 14px; margin-bottom: 10px; }
    .btn { border: 0; border-radius: 10px; padding: 9px 14px; font-weight: 700; font-size: 13px; cursor: pointer; background: var(--blue); color: #fff; }
    .btn:disabled { opacity: 0.55; cursor: not-allowed; }
    .btn-brand { background: linear-gradient(135deg, #833ab4, #e1306c); color: #fff; }
    .btn-gold { background: linear-gradient(135deg, #f6d365, #d4af37); color: #140e02; }
    .btn-red { background: rgba(239,68,68,0.16); color: #fca5a5; border: 1px solid rgba(239,68,68,0.4); }
    .btn-green { background: rgba(16,185,129,0.2); color: #86efac; border: 1px solid rgba(34,197,94,0.45); }
    .btn-ghost { background: var(--card2); color: var(--txt); border: 1px solid var(--line); }
    .stats-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(155px, 1fr)); gap: 10px; margin-bottom: 16px; }
    .stat-card { background: var(--card); border: 1px solid var(--line); border-radius: 14px; padding: 13px; }
    .stat-val { font-size: 22px; font-weight: 800; margin-top: 4px; }
    .tabs { display: flex; gap: 8px; overflow-x: auto; padding-bottom: 8px; margin-bottom: 14px; border-bottom: 1px solid var(--line); }
    .tab-btn { white-space: nowrap; background: var(--card); color: var(--muted); border: 1px solid var(--line); border-radius: 999px; padding: 8px 14px; font-size: 13px; font-weight: 700; cursor: pointer; }
    .tab-btn.active { background: linear-gradient(135deg, rgba(131,58,180,0.28), rgba(225,48,108,0.28)); color: #fff; border-color: var(--pink); }
    .card { background: var(--card); border: 1px solid var(--line); border-radius: 14px; padding: 14px; margin-bottom: 10px; }
    .row-between { display: flex; align-items: center; justify-content: space-between; gap: 10px; flex-wrap: wrap; }
    .muted { color: var(--muted); font-size: 12px; }
    .pill { display: inline-block; padding: 2px 8px; border-radius: 999px; font-size: 11px; font-weight: 700; }
    .pill-ok { background: rgba(34,197,94,0.16); color: #86efac; }
    .pill-ban { background: rgba(239,68,68,0.18); color: #fca5a5; }
    .pill-warn { background: rgba(245,158,11,0.18); color: #fcd34d; }
    .pill-gold { background: rgba(245,197,66,0.18); color: var(--gold); }
    .hidden { display: none !important; }
    .grid-cards { display: grid; grid-template-columns: repeat(auto-fill, minmax(290px, 1fr)); gap: 12px; }
    .media-thumb { width: 100%; max-height: 200px; object-fit: cover; border-radius: 10px; background: #000; margin: 8px 0; }
    .avatar { width: 42px; height: 42px; border-radius: 50%; object-fit: cover; background: var(--card2); display: grid; place-items: center; font-weight: 800; flex-shrink: 0; }
    .toast { position: fixed; bottom: 18px; right: 18px; background: #1e293b; color: #fff; border: 1px solid var(--line); padding: 10px 16px; border-radius: 12px; z-index: 99; box-shadow: 0 10px 28px rgba(0,0,0,0.45); font-size: 13px; }
  </style>
</head>
<body>
  <header>
    <div class="brand-bar"></div>
    <div class="hdr-inner">
      <div class="brand">
        <span>${workerTitle}</span>
        <span class="badge-pill">Firebase + R2 Worker</span>
      </div>
      <div id="hdrUserWrap" class="hidden" style="display:flex;align-items:center;gap:8px">
        <span id="hdrEmail" class="muted"></span>
        <button type="button" class="btn btn-ghost" onclick="refreshAllData()">Refresh</button>
        <button type="button" class="btn btn-red" onclick="adminSignOut()">Sign out</button>
      </div>
    </div>
  </header>

  <main>
    <section id="loginSection" class="auth-box">
      <h2 style="margin:0 0 6px">${workerTitle}</h2>
      <p class="muted" style="margin:0 0 16px">Sign in with authorized Picxora Admin (<code>${adminEmail}</code>) to manage users, posts, verification, and R2 media.</p>
      <button type="button" class="btn btn-brand" style="width:100%;padding:11px;margin-bottom:12px" onclick="adminGoogleLogin()">Continue with Google (Admin)</button>
      <div class="muted" style="text-align:center;margin:10px 0">or sign in with email & password</div>
      <input id="loginEmail" class="field" type="email" placeholder="Admin email" value="${adminEmail}">
      <input id="loginPass" class="field" type="password" placeholder="Password">
      <button type="button" class="btn" style="width:100%;padding:10px" onclick="adminEmailLogin()">Sign In</button>
      <button type="button" class="btn btn-ghost" style="width:100%;padding:9px;margin-top:8px" onclick="adminForgotPassword()">Forgot Password? (Reset via Email)</button>
      <div id="loginMsg" class="muted" style="color:#fca5a5;margin-top:10px"></div>
    </section>

    <section id="dashSection" class="hidden">
      <div id="statsGrid" class="stats-grid"></div>
      <div class="tabs">
        <button class="tab-btn active" onclick="switchTab('users', this)">Users &amp; Bans</button>
        <button class="tab-btn" onclick="switchTab('requests', this)">Verification Requests</button>
        <button class="tab-btn" onclick="switchTab('content', this)">Posts, Reels &amp; Reports</button>
        <button class="tab-btn" onclick="switchTab('r2', this)">R2 Media &amp; Music</button>
        <button class="tab-btn" onclick="switchTab('config', this)">Firebase Worker Config</button>
      </div>
      <div id="tabBody"></div>
    </section>
  </main>

  <div id="toast" class="toast hidden"></div>

  <script type="module">
    import { initializeApp } from "https://www.gstatic.com/firebasejs/10.12.5/firebase-app.js";
    import { getAuth, GoogleAuthProvider, signInWithPopup, signInWithEmailAndPassword, sendPasswordResetEmail, signOut, onAuthStateChanged } from "https://www.gstatic.com/firebasejs/10.12.5/firebase-auth.js";
    import { getFirestore, collection, doc, getDocs, setDoc, updateDoc, deleteDoc, addDoc, query, limit, serverTimestamp } from "https://www.gstatic.com/firebasejs/10.12.5/firebase-firestore.js";

    const ADMIN_UID = "${adminUid}";
    const ADMIN_EMAIL = "${adminEmail}";
    const WORKER_NAME = "${workerTitle}";
    const R2_PUBLIC_BASE = "${r2Base}";
    const app = initializeApp(${cfgJson});
    const auth = getAuth(app);
    const db = getFirestore(app);

    let currentUser = null;
    let activeTab = "users";
    let userFilter = "all";
    let searchTerm = "";
    let cache = { users: [], posts: [], reels: [], stories: [], requests: [], reports: [], tracks: [], r2: [] };

    const $ = id => document.getElementById(id);
    const esc = s => String(s ?? "").replace(/[&<>"']/g, c => ({ "&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;" }[c]));

    function toast(msg) {
      const el = $("toast");
      el.textContent = msg;
      el.classList.remove("hidden");
      clearTimeout(window._tTimer);
      window._tTimer = setTimeout(() => el.classList.add("hidden"), 3200);
    }

    async function apiFetch(path, opts = {}) {
      if (!currentUser) throw new Error("Not signed in");
      const idToken = await currentUser.getIdToken();
      const headers = new Headers(opts.headers || {});
      headers.set("Authorization", "Bearer " + idToken);
      const res = await fetch(path, { ...opts, headers });
      const data = await res.json().catch(() => ({}));
      if (!res.ok) throw new Error(data.error || ("HTTP " + res.status));
      return data;
    }

    function isAdminUser(u) {
      if (!u) return false;
      return u.uid === ADMIN_UID || (u.email || "").toLowerCase() === ADMIN_EMAIL.toLowerCase();
    }

    onAuthStateChanged(auth, async u => {
      if (u && !isAdminUser(u)) {
        $("loginMsg").textContent = "Access denied for " + (u.email || u.uid) + ". Admin only.";
        await signOut(auth);
        return;
      }
      currentUser = u;
      $("loginSection").classList.toggle("hidden", !!u);
      $("dashSection").classList.toggle("hidden", !u);
      $("hdrUserWrap").classList.toggle("hidden", !u);
      if (u) {
        $("hdrEmail").textContent = u.email || u.uid;
        await window.syncWorkerConfigToFirebase(true);
        await window.refreshAllData();
      }
    });

    window.syncWorkerConfigToFirebase = async (silent = false) => {
      try {
        await setDoc(doc(db, "appConfig", "worker"), {
          workerName: WORKER_NAME,
          workerUrl: window.location.origin,
          uploadWorkerUrl: "https://picxora-upload.dangerking0d.workers.dev",
          projectId: "${FIREBASE_WEB_CONFIG.projectId}",
          repo: "Zen-Z786/Picxora",
          updatedBy: currentUser?.email || ADMIN_EMAIL,
          updatedAt: serverTimestamp()
        }, { merge: true });
        if (!silent) toast("Worker name saved in Firebase appConfig/worker");
      } catch (e) {
        if (!silent) toast("Config sync error: " + e.message);
      }
    };

    window.adminGoogleLogin = async () => {
      $("loginMsg").textContent = "";
      try {
        await signInWithPopup(auth, new GoogleAuthProvider());
      } catch (e) {
        $("loginMsg").textContent = e.message;
      }
    };

    window.adminEmailLogin = async () => {
      const msgEl = $("loginMsg");
      msgEl.style.color = "#fca5a5";
      msgEl.textContent = "";
      try {
        await signInWithEmailAndPassword(auth, $("loginEmail").value.trim(), $("loginPass").value);
      } catch (e) {
        msgEl.textContent = e.message;
      }
    };

    window.adminForgotPassword = async () => {
      const msgEl = $("loginMsg");
      const email = ($("loginEmail")?.value || "").trim().toLowerCase();
      msgEl.style.color = "#fca5a5";
      if (!email) {
        msgEl.textContent = "Please enter your admin email first.";
        return;
      }
      if (email !== ADMIN_EMAIL.toLowerCase()) {
        msgEl.textContent = "Password reset here is restricted to admin email (" + ADMIN_EMAIL + ").";
        return;
      }
      try {
        await sendPasswordResetEmail(auth, email);
        msgEl.style.color = "#86efac";
        msgEl.textContent = "Password reset link sent to " + email;
      } catch (e) {
        msgEl.textContent = e.message;
      }
    };

    window.adminSignOut = async () => {
      await signOut(auth);
    };

    window.refreshAllData = async () => {
      $("tabBody").innerHTML = '<div class="card muted">Loading Picxora Firestore &amp; Cloudflare R2 data...</div>';
      try {
        const [uSnap, pSnap, rSnap, sSnap, reqSnap, repSnap, trSnap, r2Data] = await Promise.all([
          getDocs(query(collection(db, "users"), limit(200))),
          getDocs(query(collection(db, "posts"), limit(120))),
          getDocs(query(collection(db, "reels"), limit(100))).catch(() => ({ docs: [] })),
          getDocs(query(collection(db, "stories"), limit(100))).catch(() => ({ docs: [] })),
          getDocs(query(collection(db, "paymentSubmissions"), limit(100))).catch(() => ({ docs: [] })),
          getDocs(query(collection(db, "reports"), limit(100))).catch(() => ({ docs: [] })),
          getDocs(query(collection(db, "audioTracks"), limit(100))).catch(() => ({ docs: [] })),
          apiFetch("/api/r2/list").catch(() => ({ objects: [] }))
        ]);
        cache.users = uSnap.docs.map(d => ({ uid: d.id, ...d.data() }));
        cache.posts = pSnap.docs.map(d => ({ id: d.id, ...d.data() }));
        cache.reels = rSnap.docs.map(d => ({ id: d.id, ...d.data() }));
        cache.stories = sSnap.docs.map(d => ({ id: d.id, ...d.data() }));
        cache.requests = reqSnap.docs.map(d => ({ id: d.id, ...d.data() }));
        cache.reports = repSnap.docs.map(d => ({ id: d.id, ...d.data() }));
        cache.tracks = trSnap.docs.map(d => ({ id: d.id, ...d.data() }));
        cache.r2 = r2Data.objects || [];
        renderStats();
        renderActiveTab();
      } catch (e) {
        $("tabBody").innerHTML = '<div class="card" style="color:#fca5a5">Load error: ' + esc(e.message) + '</div>';
      }
    };

    function renderStats() {
      const totalUsers = cache.users.length;
      const verified = cache.users.filter(u => u.isVerified).length;
      const banned = cache.users.filter(u => u.isBanned).length;
      const disabled = cache.users.filter(u => u.isDeactivated).length;
      const pendingReq = cache.requests.filter(r => r.status === "pending").length;
      const totalBytes = cache.r2.reduce((a, o) => a + (o.size || 0), 0);
      const totalMb = (totalBytes / (1024 * 1024)).toFixed(2);
      const reelsCount = cache.reels.length + cache.posts.filter(p => p.isReel).length;
      $("statsGrid").innerHTML = [
        ["Users", totalUsers, verified + " verified"],
        ["Banned / Disabled", banned + " / " + disabled, "moderation states"],
        ["Posts / Reels", cache.posts.length + " / " + reelsCount, cache.stories.length + " stories"],
        ["Pending Requests", pendingReq, cache.reports.length + " safety reports"],
        ["R2 Media Files", cache.r2.length, totalMb + " MB stored"]
      ].map(([lbl, val, sub]) => '<div class="stat-card"><div class="muted">' + esc(lbl) + '</div><div class="stat-val">' + esc(val) + '</div><div class="muted">' + esc(sub) + '</div></div>').join("");
    }

    window.switchTab = (tab, btn) => {
      activeTab = tab;
      document.querySelectorAll(".tab-btn").forEach(b => b.classList.remove("active"));
      if (btn) btn.classList.add("active");
      renderActiveTab();
    };

    window.setSearchTerm = val => {
      searchTerm = (val || "").toLowerCase();
      renderActiveTab(true);
    };

    window.setUserFilter = f => {
      userFilter = f;
      renderActiveTab();
    };

    function renderActiveTab(keepInput = false) {
      if (activeTab === "users") renderUsersTab(keepInput);
      else if (activeTab === "requests") renderRequestsTab();
      else if (activeTab === "content") renderContentTab();
      else if (activeTab === "r2") renderR2Tab(keepInput);
      else if (activeTab === "config") renderConfigTab();
    }

    function renderUsersTab(keepInput) {
      const rows = cache.users.filter(u => {
        if (userFilter === "verified" && !u.isVerified) return false;
        if (userFilter === "banned" && !u.isBanned) return false;
        if (userFilter === "disabled" && !u.isDeactivated) return false;
        if (!searchTerm) return true;
        return [u.fullName, u.displayName, u.username, u.email, u.uid].some(v => String(v || "").toLowerCase().includes(searchTerm));
      });
      const listHtml = rows.map(u => {
        const display = u.fullName || u.displayName || u.username || "Member";
        const avatarSrc = u.avatarUrl || u.photoURL || "";
        const avatar = avatarSrc
          ? '<img class="avatar" src="' + esc(avatarSrc) + '" alt="">'
          : '<div class="avatar">' + esc(display[0].toUpperCase()) + '</div>';
        const statusBadges = [
          u.isVerified ? '<span class="pill pill-gold">' + (u.verifiedTier === "creator_699" ? "PRO" : "VERIFIED") + '</span>' : '',
          u.isBanned ? '<span class="pill pill-ban">BANNED</span>' : '<span class="pill pill-ok">ACTIVE</span>',
          u.isDeactivated ? '<span class="pill pill-warn">DISABLED</span>' : ''
        ].join(" ");
        const isAdminSelf = u.uid === ADMIN_UID || (u.email || "").toLowerCase() === ADMIN_EMAIL.toLowerCase();
        return '<div class="card">'
          + '<div class="row-between">'
          + '  <div style="display:flex;align-items:center;gap:10px;min-width:0">' + avatar
          + '    <div style="min-width:0"><b>' + esc(display) + '</b> ' + statusBadges
          + '      <div class="muted">' + (u.username ? "@" + esc(u.username) + " • " : "") + esc(u.email || u.uid) + '</div>'
          + '    </div>'
          + '  </div>'
          + '  <div style="display:flex;gap:6px;flex-wrap:wrap">'
          + '    <button class="btn btn-ghost" onclick="grantBadge(\\'' + esc(u.uid) + '\\', \\'verified_399\\', 30)">Blue Tick ₹399 (30d)</button>'
          + '    <button class="btn btn-gold" onclick="grantBadge(\\'' + esc(u.uid) + '\\', \\'creator_699\\', 30)">Creator PRO ₹699 (30d)</button>'
          + (u.isVerified ? '<button class="btn btn-red" onclick="revokeBadge(\\'' + esc(u.uid) + '\\')">Remove Badge</button>' : '')
          + (!isAdminSelf ? (u.isBanned
              ? '<button class="btn btn-green" onclick="unbanUser(\\'' + esc(u.uid) + '\\')">Unban</button>'
              : '<button class="btn btn-red" onclick="banUser(\\'' + esc(u.uid) + '\\')">Ban User</button>') : '<span class="pill pill-gold">ADMIN</span>')
          + (u.isDeactivated ? '<button class="btn btn-green" onclick="reactivateUser(\\'' + esc(u.uid) + '\\')">Reactivate</button>' : '')
          + '  </div>'
          + '</div>'
          + (u.isBanned && u.banReason ? '<div class="muted" style="color:#fca5a5;margin-top:6px">Ban reason: ' + esc(u.banReason) + '</div>' : '')
          + '</div>';
      }).join("") || '<div class="card muted">No matching users found.</div>';

      if (!keepInput || !$("usersWrap")) {
        $("tabBody").innerHTML = ''
          + '<div class="row-between" style="margin-bottom:10px">'
          + '  <div style="display:flex;gap:6px;flex-wrap:wrap">'
          + ["all","verified","banned","disabled"].map(f => '<button class="tab-btn ' + (userFilter === f ? "active" : "") + '" onclick="setUserFilter(\\'' + f + '\\')">' + f.toUpperCase() + '</button>').join("")
          + '  </div>'
          + '  <input id="adminUserSearch" class="field" style="max-width:300px;margin:0" value="' + esc(searchTerm) + '" placeholder="Search name, @username, email, UID..." oninput="setSearchTerm(this.value)">'
          + '</div>'
          + '<div id="usersWrap">' + listHtml + '</div>';
      } else {
        $("usersWrap").innerHTML = listHtml;
      }
    }

    window.grantBadge = async (uid, tier, days) => {
      const isPro = tier === "creator_699";
      const patch = {
        isVerified: true,
        verifiedTier: tier,
        verifiedUntil: days > 0 ? Date.now() + days * 86400000 : "lifetime",
        verifiedPlan: tier,
        creatorReachBoost: isPro,
        unlimitedScheduling: isPro,
        proInsightsEnabled: isPro
      };
      await updateDoc(doc(db, "users", uid), patch);
      const u = cache.users.find(x => x.uid === uid);
      if (u) Object.assign(u, patch);
      toast("Verified badge updated");
      renderStats();
      renderActiveTab(true);
    };

    window.revokeBadge = async uid => {
      const patch = { isVerified: false, verifiedTier: "", verifiedUntil: 0, verifiedPlan: "", creatorReachBoost: false, unlimitedScheduling: false, proInsightsEnabled: false };
      await updateDoc(doc(db, "users", uid), patch);
      const u = cache.users.find(x => x.uid === uid);
      if (u) Object.assign(u, patch);
      toast("Verified badge removed");
      renderStats();
      renderActiveTab(true);
    };

    window.banUser = async uid => {
      const reason = prompt("Enter ban reason:", "Community guideline violation");
      if (reason === null) return;
      const daysStr = prompt("Ban duration in days (0 = Permanent):", "7");
      if (daysStr === null) return;
      const days = Math.max(0, Number(daysStr) || 0);
      const patch = {
        isBanned: true,
        banReason: reason.trim() || "Policy violation",
        banDurationDays: days,
        banDurationLabel: days > 0 ? days + " Days" : "Permanent",
        bannedUntil: days > 0 ? Date.now() + days * 86400000 : "permanent",
        bannedAt: Date.now(),
        bannedBy: currentUser.uid
      };
      await updateDoc(doc(db, "users", uid), patch);
      const u = cache.users.find(x => x.uid === uid);
      if (u) Object.assign(u, patch);
      toast("User banned");
      renderStats();
      renderActiveTab(true);
    };

    window.unbanUser = async uid => {
      const patch = { isBanned: false, banReason: "", banDurationDays: 0, banDurationLabel: "", bannedUntil: 0, unbannedAt: Date.now() };
      await updateDoc(doc(db, "users", uid), patch);
      const u = cache.users.find(x => x.uid === uid);
      if (u) Object.assign(u, patch);
      toast("User unbanned");
      renderStats();
      renderActiveTab(true);
    };

    window.reactivateUser = async uid => {
      const patch = { isDeactivated: false, deactivatedAt: 0, deactivatedReason: "", reactivatedAt: Date.now() };
      await updateDoc(doc(db, "users", uid), patch);
      const u = cache.users.find(x => x.uid === uid);
      if (u) Object.assign(u, patch);
      toast("Account reactivated");
      renderStats();
      renderActiveTab(true);
    };

    function renderRequestsTab() {
      if (!cache.requests.length) {
        $("tabBody").innerHTML = '<div class="card muted">No creator verification requests yet.</div>';
        return;
      }
      const tsOf = r => r.createdAtMillis || (r.createdAt?.seconds ? r.createdAt.seconds * 1000 : (Date.parse(r.createdAt || "") || 0));
      const rankOf = r => ((r.status || "pending") === "pending" ? 0 : 1);
      const sorted = [...cache.requests].sort((a, b) => rankOf(a) - rankOf(b) || tsOf(b) - tsOf(a));
      $("tabBody").innerHTML = sorted.map(req => {
        const st = String(req.status || "pending").toLowerCase();
        const isPending = st === "pending";
        const pillCls = st === "approved" ? "pill-ok" : (st === "rejected" ? "pill-ban" : "pill-warn");
        const actionHtml = isPending
          ? '    <button class="btn btn-green" onclick="handleReq(\\'' + esc(req.id) + '\\', \\'' + esc(req.uid) + '\\', \\'approved\\', \\'' + esc(req.tierKey || "verified_399") + '\\', ' + Number(req.days || 30) + ')">Approve</button>'
            + '    <button class="btn btn-red" onclick="handleReq(\\'' + esc(req.id) + '\\', \\'' + esc(req.uid) + '\\', \\'rejected\\', \\'\\', 0)">Reject</button>'
          : (st === "approved"
              ? '<span class="pill pill-ok">Approved ✓</span>'
              : '<span class="pill pill-ban">Rejected</span>');
        return '<div class="card row-between">'
          + '  <div>'
          + '    <b>' + esc(req.userName || "Creator") + '</b> <span class="pill ' + pillCls + '">' + esc(st.toUpperCase()) + '</span>'
          + '    <div class="muted">' + esc(req.planTitle || req.planKey || "Verification") + ' • ' + esc(req.userEmail || req.uid) + '</div>'
          + (req.referenceNote ? '<div class="muted">' + esc(req.referenceNote) + '</div>' : '')
          + '  </div>'
          + '  <div style="display:flex;gap:6px;flex-wrap:wrap;align-items:center">'
          + actionHtml
          + '  </div>'
          + '</div>';
      }).join("");
    }

    window.handleReq = async (reqId, uid, status, tierKey, days) => {
      try {
        await updateDoc(doc(db, "paymentSubmissions", reqId), { status, reviewedAt: serverTimestamp() });
        const req = cache.requests.find(x => x.id === reqId);
        if (req) req.status = status;
        if (status === "approved" && uid) {
          await window.grantBadge(uid, tierKey || "verified_399", days || 30);
        } else if (uid) {
          await updateDoc(doc(db, "users", uid), { lastPaymentStatus: "rejected" });
        }
        toast("Request " + status);
        renderStats();
        renderRequestsTab();
      } catch (e) {
        toast("Request update failed: " + e.message);
      }
    };

    function renderContentTab() {
      const repHtml = cache.reports.length
        ? cache.reports.map(rep => '<div class="card row-between"><div><b>Report: ' + esc(rep.reason || rep.type || "Abuse") + '</b><div class="muted">Target: ' + esc(rep.targetId || rep.postId || "-") + ' • By: ' + esc(rep.reporterId || "-") + '</div></div><button class="btn btn-red" onclick="dismissReport(\\'' + esc(rep.id) + '\\')">Dismiss</button></div>').join("")
        : '<div class="card muted">No open reports.</div>';

      const postsHtml = cache.posts.slice(0, 36).map(p => {
        const img = p.thumbnailUrl || p.coverData || p.imageUrl || p.imageData || (Array.isArray(p.mediaList) ? p.mediaList[0] : "");
        const author = p.authorFullName || p.authorUsername || p.authorName || "Member";
        return '<div class="card">'
          + '<div class="row-between"><b>' + esc(author) + (p.isReel ? ' <span class="pill pill-gold">REEL</span>' : '') + '</b><button class="btn btn-red" onclick="deleteContentDoc(\\'posts\\', \\'' + esc(p.id) + '\\', \\'' + esc(p.videoUrl || img || "") + '\\')">Delete</button></div>'
          + (img && img.startsWith("http") ? '<img class="media-thumb" src="' + esc(img) + '" alt="">' : '')
          + '<div class="muted">' + esc((p.caption || "").slice(0, 120)) + '</div>'
          + '</div>';
      }).join("");

      $("tabBody").innerHTML = ''
        + '<h3>Safety Reports</h3>' + repHtml
        + '<h3 style="margin-top:18px">Recent Posts &amp; Reels (' + cache.posts.length + ')</h3><div class="grid-cards">' + postsHtml + '</div>';
    }

    window.dismissReport = async id => {
      await deleteDoc(doc(db, "reports", id));
      cache.reports = cache.reports.filter(r => r.id !== id);
      toast("Report dismissed");
      renderStats();
      renderContentTab();
    };

    window.deleteContentDoc = async (col, id, mediaUrl) => {
      if (!confirm("Delete this item permanently?")) return;
      await deleteDoc(doc(db, col, id));
      if (mediaUrl && mediaUrl.includes("/")) {
        const key = mediaUrl.startsWith(R2_PUBLIC_BASE + "/")
          ? decodeURIComponent(mediaUrl.slice((R2_PUBLIC_BASE + "/").length))
          : "";
        if (key) {
          await apiFetch("/api/r2/delete?key=" + encodeURIComponent(key), { method: "DELETE" }).catch(() => {});
          cache.r2 = cache.r2.filter(o => o.key !== key);
        }
      }
      cache[col] = cache[col].filter(x => x.id !== id);
      toast("Content deleted");
      renderStats();
      renderContentTab();
    };

    function renderR2Tab(keepInput) {
      const files = cache.r2.filter(o => !searchTerm || o.key.toLowerCase().includes(searchTerm));
      const listHtml = files.slice(0, 150).map(o => {
        const url = R2_PUBLIC_BASE + "/" + encodeURIComponent(o.key);
        const sizeKb = (o.size / 1024).toFixed(1);
        return '<div class="card row-between">'
          + '  <div style="min-width:0;flex:1"><b style="word-break:break-all">' + esc(o.key) + '</b><div class="muted">' + sizeKb + ' KB • <a style="color:#60a5fa" target="_blank" href="' + esc(url) + '">Open</a></div></div>'
          + '  <button class="btn btn-red" onclick="deleteR2Key(\\'' + esc(o.key) + '\\')">Delete R2</button>'
          + '</div>';
      }).join("") || '<div class="card muted">No R2 objects match filter.</div>';

      if (!keepInput || !$("r2Wrap")) {
        $("tabBody").innerHTML = ''
          + '<div class="card" style="margin-bottom:14px">'
          + '  <b>Upload Music Track to Picxora R2 + Firestore</b>'
          + '  <div style="display:flex;gap:8px;flex-wrap:wrap;margin-top:8px">'
          + '    <input id="musicTitleInp" class="field" style="flex:1;min-width:170px;margin:0" placeholder="Track title">'
          + '    <input id="musicArtistInp" class="field" style="flex:1;min-width:150px;margin:0" placeholder="Artist name">'
          + '    <input id="musicFileInp" type="file" accept="audio/*" class="field" style="flex:1;min-width:200px;margin:0">'
          + '    <button class="btn btn-gold" onclick="uploadMusicToR2()">Upload Music</button>'
          + '  </div>'
          + '</div>'
          + '<div class="row-between" style="margin-bottom:10px">'
          + '  <b>Bucket Objects (' + cache.r2.length + ')</b>'
          + '  <input class="field" style="max-width:280px;margin:0" value="' + esc(searchTerm) + '" placeholder="Filter filename..." oninput="setSearchTerm(this.value)">'
          + '</div>'
          + '<div id="r2Wrap">' + listHtml + '</div>';
      } else {
        $("r2Wrap").innerHTML = listHtml;
      }
    }

    function renderConfigTab() {
      $("tabBody").innerHTML = ''
        + '<div class="card">'
        + '  <h3 style="margin-top:0">Firebase &amp; Cloudflare Worker Config</h3>'
        + '  <div class="muted" style="line-height:1.7">'
        + '    <div><b>Worker Name (Firebase):</b> <code>' + esc(WORKER_NAME) + '</code></div>'
        + '    <div><b>Worker Endpoint:</b> <code>' + esc(window.location.origin) + '</code></div>'
        + '    <div><b>Firebase Project:</b> <code>${FIREBASE_WEB_CONFIG.projectId}</code></div>'
        + '    <div><b>GitHub Repo:</b> <code>Zen-Z786/Picxora</code></div>'
        + '  </div>'
        + '  <div style="margin-top:12px">'
        + '    <button class="btn btn-brand" onclick="syncWorkerConfigToFirebase(false)">Sync Worker Name to Firebase (appConfig/worker)</button>'
        + '  </div>'
        + '</div>';
    }

    window.deleteR2Key = async key => {
      if (!confirm("Delete R2 file permanently? " + key)) return;
      await apiFetch("/api/r2/delete?key=" + encodeURIComponent(key), { method: "DELETE" });
      cache.r2 = cache.r2.filter(o => o.key !== key);
      toast("Deleted from R2");
      renderStats();
      renderActiveTab(true);
    };

    window.uploadMusicToR2 = async () => {
      const title = ($("musicTitleInp")?.value || "").trim();
      const artist = ($("musicArtistInp")?.value || "").trim() || "Picxora Audio";
      const file = $("musicFileInp")?.files?.[0];
      if (!title || !file) { alert("Enter title and select audio file."); return; }
      const form = new FormData();
      form.append("file", file);
      form.append("name", "music-" + Date.now() + "-" + file.name.replace(/[^a-zA-Z0-9._-]/g, "_"));
      const up = await apiFetch("/api/r2/upload", { method: "POST", body: form });
      await addDoc(collection(db, "audioTracks"), {
        title,
        artist,
        audioUrl: up.url,
        source: "cloudflare",
        isAdminTrack: true,
        creatorId: currentUser.uid,
        createdAt: serverTimestamp()
      });
      toast("Music uploaded & published");
      await window.refreshAllData();
    };
  </script>
</body>
</html>`;
}

async function handlePublicUpload(request, env, url) {
  if (!env.MEDIA_BUCKET) {
    return jsonResponse({ error: "MEDIA_BUCKET R2 binding not configured" }, 500);
  }
  const form = await request.formData();
  const file = form.get("file");
  if (!file || typeof file.stream !== "function") {
    return jsonResponse({ error: "Missing multipart file field" }, 400);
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
    workerName: WORKER_DISPLAY_NAME,
    name: key,
    url: publicMediaUrl(url, env, key)
  });
}

function renderCallHtml() {
  return `<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no" />
  <title>Picxora Call</title>
  <style>
    * { box-sizing: border-box; margin: 0; padding: 0; -webkit-tap-highlight-color: transparent; }
    html, body { width: 100%; height: 100%; overflow: hidden; background: #090b12; color: #fff; font-family: system-ui, -apple-system, sans-serif; }
    .stage { position: relative; width: 100%; height: 100%; background: radial-gradient(circle at 50% 28%, #1c1836 0%, #090b12 72%); overflow: hidden; }
    #remoteVideo { position: absolute; inset: 0; width: 100%; height: 100%; object-fit: cover; background: transparent; display: none; }
    #remoteVideo.active { display: block; }
    .wait-center { position: absolute; inset: 0; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 12px; padding: 24px; text-align: center; }
    .wait-center.hidden { display: none; }
    .avatar { width: 106px; height: 106px; border-radius: 50%; background: linear-gradient(135deg, #833ab4, #e1306c, #f59e0b); display: flex; align-items: center; justify-content: center; font-size: 40px; font-weight: 800; color: #fff; overflow: hidden; border: 3px solid rgba(255,255,255,0.28); box-shadow: 0 12px 36px rgba(0,0,0,0.45); }
    .avatar img { width: 100%; height: 100%; object-fit: cover; }
    .name { font-size: 24px; font-weight: 700; letter-spacing: -0.2px; }
    .status { font-size: 14px; color: rgba(255,255,255,0.78); }
    .top-bar { position: absolute; top: 14px; left: 14px; right: 128px; display: flex; flex-direction: column; align-items: flex-start; gap: 6px; z-index: 20; pointer-events: none; }
    .pill { display: inline-flex; align-items: center; gap: 6px; padding: 6px 12px; border-radius: 999px; background: rgba(12, 15, 24, 0.56); backdrop-filter: blur(12px); border: 1px solid rgba(255,255,255,0.12); font-size: 12px; font-weight: 600; letter-spacing: 0.1px; }
    .reconnect-banner { position: absolute; top: 50%; left: 50%; transform: translate(-50%, -50%); padding: 10px 18px; border-radius: 999px; background: rgba(180, 83, 9, 0.92); color: #fff; font-size: 14px; font-weight: 700; letter-spacing: 0.2px; z-index: 28; display: none; box-shadow: 0 8px 24px rgba(0,0,0,0.45); backdrop-filter: blur(8px); }
    .reconnect-banner.show { display: inline-flex; align-items: center; gap: 8px; }
    .pip-wrap { position: absolute; top: 14px; right: 14px; width: 104px; height: 150px; border-radius: 16px; overflow: hidden; border: 1.5px solid rgba(255,255,255,0.45); background: #000; z-index: 25; box-shadow: 0 8px 24px rgba(0,0,0,0.5); }
    .pip-wrap.hidden { display: none; }
    #localVideo { width: 100%; height: 100%; object-fit: cover; transform: scaleX(-1); }
    #localVideo.back { transform: none; }
    .controls { position: absolute; left: 12px; right: 12px; bottom: 20px; display: flex; justify-content: space-evenly; align-items: center; padding: 12px 8px; border-radius: 26px; background: rgba(12, 14, 22, 0.58); border: 1px solid rgba(255,255,255,0.12); backdrop-filter: blur(18px); z-index: 30; box-shadow: 0 12px 32px rgba(0,0,0,0.42); }
    .btn-col { display: flex; flex-direction: column; align-items: center; gap: 5px; }
    .btn { width: 46px; height: 46px; border-radius: 50%; border: 1px solid rgba(255,255,255,0.14); background: rgba(255,255,255,0.12); color: #fff; display: flex; align-items: center; justify-content: center; cursor: pointer; transition: transform 0.14s ease, background 0.14s ease; }
    .btn:active { transform: scale(0.92); }
    .btn svg { width: 21px; height: 21px; stroke: currentColor; fill: none; stroke-width: 2; stroke-linecap: round; stroke-linejoin: round; }
    .btn.active { background: #fff; color: #111827; border-color: #fff; }
    .btn.end { background: #ef4444; color: #fff; border-color: rgba(255,255,255,0.2); }
    .lbl { font-size: 10.5px; color: rgba(255,255,255,0.92); font-weight: 600; letter-spacing: 0.1px; }
    body.pip-mode .top-bar, body.pip-mode .controls, body.pip-mode .pip-wrap { display: none !important; }
    body.pip-mode .avatar { width: 56px; height: 56px; font-size: 22px; }
    body.pip-mode .name { font-size: 14px; }
    body.pip-mode .status { font-size: 11px; }
  </style>
</head>
<body>
  <div class="stage">
    <video id="remoteVideo" autoplay playsinline></video>
    <div id="waitCenter" class="wait-center">
      <div id="avatarBox" class="avatar"></div>
      <div id="partnerNameEl" class="name">Picxora Call</div>
      <div id="statusText" class="status">Connecting...</div>
    </div>

    <div class="top-bar">
      <div id="callBadge" class="pill">Picxora Call</div>
      <div id="topTimer" class="pill" style="display:none;">00:00</div>
    </div>

    <div id="reconnectBanner" class="reconnect-banner">Reconnecting...</div>

    <div id="pipWrap" class="pip-wrap hidden">
      <video id="localVideo" autoplay playsinline muted></video>
    </div>

    <div class="controls">
      <div class="btn-col">
        <button id="muteBtn" class="btn" aria-label="Mute">
          <svg viewBox="0 0 24 24"><rect x="9" y="2" width="6" height="11" rx="3"/><path d="M5 10a7 7 0 0 0 14 0"/><path d="M12 19v3"/><path d="M8 22h8"/></svg>
        </button>
        <span id="muteLbl" class="lbl">Mute</span>
      </div>
      <div class="btn-col">
        <button id="speakerBtn" class="btn" aria-label="Speaker">
          <svg viewBox="0 0 24 24"><polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"/><path d="M15.54 8.46a5 5 0 0 1 0 7.07"/><path d="M19.07 4.93a10 10 0 0 1 0 14.14"/></svg>
        </button>
        <span id="speakerLbl" class="lbl">Speaker</span>
      </div>
      <div id="camCol" class="btn-col">
        <button id="camBtn" class="btn" aria-label="Camera">
          <svg viewBox="0 0 24 24"><path d="m22 8-6 4 6 4V8Z"/><rect x="2" y="6" width="14" height="12" rx="2"/></svg>
        </button>
        <span id="camLbl" class="lbl">Camera</span>
      </div>
      <div id="flipCol" class="btn-col">
        <button id="flipBtn" class="btn" aria-label="Flip">
          <svg viewBox="0 0 24 24"><path d="M11 19H4a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2h5"/><path d="M13 5h7a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2h-5"/><circle cx="12" cy="12" r="3"/><path d="m18 22-3-3 3-3"/><path d="m6 2 3 3-3 3"/></svg>
        </button>
        <span class="lbl">Flip</span>
      </div>
      <div id="screenCol" class="btn-col">
        <button id="screenBtn" class="btn" aria-label="Share Screen">
          <svg viewBox="0 0 24 24"><rect x="2" y="3" width="20" height="14" rx="2"/><path d="M8 21h8M12 17v4M12 7v6M9.5 9.5 12 7l2.5 2.5"/></svg>
        </button>
        <span id="screenLbl" class="lbl">Share</span>
      </div>
      <div class="btn-col">
        <button id="endBtn" class="btn end" aria-label="End">
          <svg viewBox="0 0 24 24"><path d="M10.68 13.31a16 16 0 0 0 3.41 2.6l1.27-1.27a2 2 0 0 1 2.11-.45c.92.34 1.88.58 2.86.71A2 2 0 0 1 22 16.92v3a2 2 0 0 1-2.18 2 19.79 19.79 0 0 1-8.63-3.07 19.42 19.42 0 0 1-6-6A19.79 19.79 0 0 1 2.12 4.18 2 2 0 0 1 4.11 2h3a2 2 0 0 1 2 1.72c.13.98.37 1.94.71 2.86a2 2 0 0 1-.45 2.11L8.09 9.96"/><line x1="23" y1="1" x2="1" y2="23"/></svg>
        </button>
        <span class="lbl">End</span>
      </div>
    </div>
  </div>

  <script>
    const params = new URLSearchParams(location.search);
    const callId = params.get("callId") || "";
    const isCaller = params.get("isCaller") === "1";
    const isVideo = params.get("isVideo") === "1";
    const partnerName = params.get("partnerName") || "Picxora User";
    const partnerAvatar = params.get("partnerAvatar") || "";

    const remoteVideo = document.getElementById("remoteVideo");
    const localVideo = document.getElementById("localVideo");
    const waitCenter = document.getElementById("waitCenter");
    const avatarBox = document.getElementById("avatarBox");
    const partnerNameEl = document.getElementById("partnerNameEl");
    const statusText = document.getElementById("statusText");
    const callBadge = document.getElementById("callBadge");
    const topTimer = document.getElementById("topTimer");
    const reconnectBanner = document.getElementById("reconnectBanner");
    const pipWrap = document.getElementById("pipWrap");
    const muteBtn = document.getElementById("muteBtn");
    const muteLbl = document.getElementById("muteLbl");
    const speakerBtn = document.getElementById("speakerBtn");
    const camCol = document.getElementById("camCol");
    const camBtn = document.getElementById("camBtn");
    const camLbl = document.getElementById("camLbl");
    const flipCol = document.getElementById("flipCol");
    const flipBtn = document.getElementById("flipBtn");
    const screenCol = document.getElementById("screenCol");
    const screenBtn = document.getElementById("screenBtn");
    const screenLbl = document.getElementById("screenLbl");
    const endBtn = document.getElementById("endBtn");

    partnerNameEl.textContent = partnerName;
    callBadge.textContent = isVideo ? "Picxora Video Call" : "Picxora Voice Call";
    if (partnerAvatar) {
      const img = document.createElement("img");
      img.src = partnerAvatar;
      img.onerror = () => { avatarBox.textContent = (partnerName[0] || "P").toUpperCase(); };
      avatarBox.appendChild(img);
    } else {
      avatarBox.textContent = (partnerName[0] || "P").toUpperCase();
    }

    if (!isVideo) {
      camCol.style.display = "none";
      flipCol.style.display = "none";
      screenCol.style.display = "none";
    }

    let pc = null;
    let localStream = null;
    let cameraTrack = null;
    let screenStream = null;
    let screenCanvas = null;
    let screenCtx = null;
    let isScreenSharing = false;
    let screenImgBusy = false;
    const remoteStream = new MediaStream();
    remoteVideo.srcObject = remoteStream;
    remoteVideo.muted = false;
    let pendingCandidates = [];
    let pendingOffer = null;
    let pendingAnswer = null;
    let isMuted = false;
    let isSpeaker = isVideo;
    let isCamOff = false;
    let facingMode = "user";
    let connectedSince = 0;
    let timerIv = null;

    const SVG_MIC_ON = '<svg viewBox="0 0 24 24"><rect x="9" y="2" width="6" height="11" rx="3"/><path d="M5 10a7 7 0 0 0 14 0"/><path d="M12 19v3"/><path d="M8 22h8"/></svg>';
    const SVG_MIC_OFF = '<svg viewBox="0 0 24 24"><line x1="2" y1="2" x2="22" y2="22"/><path d="M18.89 13.23A7.12 7.12 0 0 0 19 10"/><path d="M5 10a7 7 0 0 0 11.95 4.95"/><path d="M9 5a3 3 0 0 1 6 0v5"/><path d="M12 19v3"/><path d="M8 22h8"/></svg>';
    const SVG_SPEAKER_ON = '<svg viewBox="0 0 24 24"><polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"/><path d="M15.54 8.46a5 5 0 0 1 0 7.07"/><path d="M19.07 4.93a10 10 0 0 1 0 14.14"/></svg>';
    const SVG_SPEAKER_OFF = '<svg viewBox="0 0 24 24"><polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"/><line x1="22" y1="9" x2="16" y2="15"/><line x1="16" y1="9" x2="22" y2="15"/></svg>';
    const SVG_CAM_ON = '<svg viewBox="0 0 24 24"><path d="m22 8-6 4 6 4V8Z"/><rect x="2" y="6" width="14" height="12" rx="2"/></svg>';
    const SVG_CAM_OFF = '<svg viewBox="0 0 24 24"><path d="M16 16v1a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h2l10 10Z"/><path d="m22 8-6 4 6 4V8Z"/><line x1="2" y1="2" x2="22" y2="22"/></svg>';

    function syncSpeakerVolume() {
      remoteVideo.volume = isSpeaker ? 0.68 : 0.92;
    }

    syncSpeakerVolume();
    if (isSpeaker) speakerBtn.classList.add("active");

    function startTimer() {
      if (timerIv) return;
      connectedSince = Date.now();
      topTimer.style.display = "inline-flex";
      timerIv = setInterval(() => {
        const sec = Math.max(0, Math.floor((Date.now() - connectedSince) / 1000));
        const mm = String(Math.floor(sec / 60)).padStart(2, "0");
        const ss = String(sec % 60).padStart(2, "0");
        const fmt = mm + ":" + ss;
        topTimer.textContent = fmt;
        if (!remoteVideo.classList.contains("active")) {
          statusText.textContent = fmt;
        }
      }, 1000);
    }

    async function loadIceServers() {
      const fallback = [
        { urls: ["stun:stun.cloudflare.com:3478", "stun:stun.l.google.com:19302"] }
      ];
      try {
        const res = await fetch("/turn-credentials");
        if (!res.ok) return fallback;
        const data = await res.json();
        return (data.iceServers || []).concat(fallback);
      } catch {
        return fallback;
      }
    }

    async function tuneSenderBitrate(sender) {
      if (!sender || !sender.getParameters || !sender.setParameters || !sender.track) return;
      try {
        const params = sender.getParameters();
        if (!params.encodings || params.encodings.length === 0) params.encodings = [{}];
        if (sender.track.kind === "video") {
          params.encodings[0].maxBitrate = 1800000;
          params.encodings[0].maxFramerate = 30;
          params.degradationPreference = "maintain-framerate";
        } else if (sender.track.kind === "audio") {
          params.encodings[0].maxBitrate = 64000;
        }
        await sender.setParameters(params);
      } catch {}
    }

    async function acquireLocalMedia() {
      const audioCfg = {
        echoCancellation: true,
        noiseSuppression: true,
        autoGainControl: true,
        channelCount: { ideal: 1 },
        googEchoCancellation: true,
        googEchoCancellation2: true,
        googDAEchoCancellation: true,
        googNoiseSuppression: true,
        googNoiseSuppression2: true,
        googAutoGainControl: true,
        googAutoGainControl2: true,
        googHighpassFilter: true,
        googTypingNoiseDetection: true
      };
      const primary = {
        audio: audioCfg,
        video: isVideo ? {
          facingMode: { ideal: facingMode },
          width: { ideal: 1280 },
          height: { ideal: 720 },
          frameRate: { ideal: 30, max: 30 }
        } : false
      };
      try {
        return await navigator.mediaDevices.getUserMedia(primary);
      } catch {
        return await navigator.mediaDevices.getUserMedia({
          audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true },
          video: isVideo ? { facingMode: { ideal: facingMode } } : false
        });
      }
    }

    async function initCall() {
      try {
        const iceServers = await loadIceServers();
        localStream = await acquireLocalMedia();
        cameraTrack = localStream.getVideoTracks()[0] || null;
        if (isVideo && cameraTrack) {
          localVideo.srcObject = localStream;
          localVideo.play().catch(() => {});
          pipWrap.classList.remove("hidden");
        }

        pc = new RTCPeerConnection({ iceServers, iceCandidatePoolSize: 6 });
        localStream.getTracks().forEach(track => {
          const sender = pc.addTrack(track, localStream);
          tuneSenderBitrate(sender);
        });

        pc.onicecandidate = (ev) => {
          if (ev.candidate && window.PicxoraCallBridge) {
            window.PicxoraCallBridge.sendCandidate(
              ev.candidate.sdpMid || "0",
              ev.candidate.sdpMLineIndex ?? 0,
              ev.candidate.candidate
            );
          }
        };

        pc.ontrack = (ev) => {
          if (ev.track) {
            const exists = remoteStream.getTracks().some(t => t.id === ev.track.id);
            if (!exists) remoteStream.addTrack(ev.track);
            ev.track.onunmute = () => {
              remoteVideo.play().catch(() => {});
              if (ev.track.kind === "video") {
                remoteVideo.classList.add("active");
                waitCenter.classList.add("hidden");
              }
            };
          }
          remoteVideo.srcObject = remoteStream;
          remoteVideo.muted = false;
          syncSpeakerVolume();
          remoteVideo.play().catch(() => {});
          if (remoteStream.getVideoTracks().length > 0 && (isVideo || (ev.track && ev.track.kind === "video"))) {
            remoteVideo.classList.add("active");
            waitCenter.classList.add("hidden");
          }
        };

        let reconnectRestartTimer = null;
        const updateConnUi = () => {
          const st = pc.iceConnectionState;
          const cst = pc.connectionState;
          if (st === "connected" || st === "completed" || cst === "connected") {
            reconnectBanner.classList.remove("show");
            if (reconnectRestartTimer) { clearTimeout(reconnectRestartTimer); reconnectRestartTimer = null; }
            startTimer();
            if (window.PicxoraCallBridge) window.PicxoraCallBridge.onCallStatus("connected");
          } else if (st === "disconnected" || st === "failed" || cst === "disconnected" || cst === "failed") {
            statusText.textContent = "Reconnecting...";
            reconnectBanner.classList.add("show");
            if (st === "failed" || cst === "failed") {
              pc.restartIce && pc.restartIce();
            } else if (!reconnectRestartTimer) {
              reconnectRestartTimer = setTimeout(() => {
                if (pc && (pc.iceConnectionState === "disconnected" || pc.connectionState === "disconnected")) {
                  pc.restartIce && pc.restartIce();
                }
              }, 2200);
            }
          } else if (st === "checking" || cst === "connecting") {
            statusText.textContent = isCaller && !connectedSince ? "Ringing..." : "Connecting...";
          }
        };
        pc.oniceconnectionstatechange = updateConnUi;
        pc.onconnectionstatechange = updateConnUi;

        if (window.PicxoraCallBridge) {
          window.PicxoraCallBridge.onPageReady();
        }

        if (isCaller) {
          const offer = await pc.createOffer({
            offerToReceiveAudio: true,
            offerToReceiveVideo: isVideo
          });
          await pc.setLocalDescription(offer);
          if (window.PicxoraCallBridge) {
            window.PicxoraCallBridge.sendOffer(offer.sdp);
          }
          statusText.textContent = "Ringing...";
        } else if (pendingOffer) {
          const sdp = pendingOffer;
          pendingOffer = null;
          await window.onRemoteOffer(sdp);
        }
        if (pendingAnswer) {
          const ans = pendingAnswer;
          pendingAnswer = null;
          await window.onRemoteAnswer(ans);
        }
      } catch (err) {
        statusText.textContent = "Media error: " + (err && err.message ? err.message : err);
      }
    }

    async function flushCandidates() {
      if (!pc || !pc.remoteDescription) return;
      const list = pendingCandidates.splice(0);
      for (const c of list) {
        try {
          await pc.addIceCandidate(new RTCIceCandidate(c));
        } catch {}
      }
    }

    window.onRemoteOffer = async (sdp) => {
      if (!sdp) return;
      if (!pc) { pendingOffer = sdp; return; }
      try {
        await pc.setRemoteDescription(new RTCSessionDescription({ type: "offer", sdp }));
        await flushCandidates();
        const answer = await pc.createAnswer();
        await pc.setLocalDescription(answer);
        if (window.PicxoraCallBridge) {
          window.PicxoraCallBridge.sendAnswer(answer.sdp);
        }
      } catch {}
    };

    window.onRemoteAnswer = async (sdp) => {
      if (!sdp) return;
      if (!pc) { pendingAnswer = sdp; return; }
      try {
        await pc.setRemoteDescription(new RTCSessionDescription({ type: "answer", sdp }));
        await flushCandidates();
      } catch {}
    };

    window.onRemoteCandidate = async (sdpMid, sdpMLineIndex, candidate) => {
      const obj = { sdpMid, sdpMLineIndex, candidate };
      if (!pc || !pc.remoteDescription) {
        pendingCandidates.push(obj);
        return;
      }
      try {
        await pc.addIceCandidate(new RTCIceCandidate(obj));
      } catch {}
    };

    window.setPipMode = (pip) => {
      document.body.classList.toggle("pip-mode", !!pip);
    };

    muteBtn.onclick = () => {
      isMuted = !isMuted;
      if (localStream) {
        localStream.getAudioTracks().forEach(t => { t.enabled = !isMuted; });
      }
      muteBtn.classList.toggle("active", isMuted);
      muteBtn.innerHTML = isMuted ? SVG_MIC_OFF : SVG_MIC_ON;
      muteLbl.textContent = isMuted ? "Unmute" : "Mute";
    };

    speakerBtn.onclick = () => {
      isSpeaker = !isSpeaker;
      speakerBtn.classList.toggle("active", isSpeaker);
      speakerBtn.innerHTML = isSpeaker ? SVG_SPEAKER_ON : SVG_SPEAKER_OFF;
      syncSpeakerVolume();
      if (window.PicxoraCallBridge) window.PicxoraCallBridge.setSpeaker(isSpeaker);
    };

    camBtn.onclick = () => {
      isCamOff = !isCamOff;
      if (localStream) {
        localStream.getVideoTracks().forEach(t => { t.enabled = !isCamOff; });
      }
      camBtn.classList.toggle("active", isCamOff);
      camBtn.innerHTML = isCamOff ? SVG_CAM_OFF : SVG_CAM_ON;
      camLbl.textContent = isCamOff ? "Cam Off" : "Camera";
      pipWrap.classList.toggle("hidden", isCamOff);
    };

    flipBtn.onclick = async () => {
      if (!isVideo || !pc || !localStream || isScreenSharing) return;
      facingMode = facingMode === "user" ? "environment" : "user";
      try {
        const nextStream = await navigator.mediaDevices.getUserMedia({
          video: { facingMode: { exact: facingMode }, width: { ideal: 1280 }, height: { ideal: 720 } }
        });
        const newTrack = nextStream.getVideoTracks()[0];
        if (newTrack) {
          cameraTrack = newTrack;
          const sender = pc.getSenders().find(s => s.track && s.track.kind === "video");
          if (sender) {
            await sender.replaceTrack(newTrack);
            tuneSenderBitrate(sender);
          }
          localStream.getVideoTracks().forEach(t => { t.stop(); localStream.removeTrack(t); });
          localStream.addTrack(newTrack);
          localVideo.srcObject = localStream;
          localVideo.classList.toggle("back", facingMode === "environment");
        }
      } catch {}
    };

    window.onNativeScreenFrame = (b64) => {
      if (!b64 || screenImgBusy) return;
      screenImgBusy = true;
      const img = new Image();
      img.onload = async () => {
        try {
          if (!screenCanvas) {
            screenCanvas = document.createElement("canvas");
            screenCanvas.width = img.width || 720;
            screenCanvas.height = img.height || 1280;
            screenCtx = screenCanvas.getContext("2d");
          } else if (screenCanvas.width !== img.width || screenCanvas.height !== img.height) {
            screenCanvas.width = img.width;
            screenCanvas.height = img.height;
          }
          screenCtx.drawImage(img, 0, 0, screenCanvas.width, screenCanvas.height);
          if (!isScreenSharing && pc) {
            isScreenSharing = true;
            screenStream = screenCanvas.captureStream(15);
            const screenTrack = screenStream.getVideoTracks()[0];
            if (screenTrack) {
              const sender = pc.getSenders().find(s => s.track && s.track.kind === "video");
              if (sender) {
                await sender.replaceTrack(screenTrack);
                tuneSenderBitrate(sender);
              }
              localVideo.srcObject = screenStream;
              localVideo.classList.add("back");
              pipWrap.classList.remove("hidden");
            }
            screenBtn.classList.add("active");
            screenLbl.textContent = "Stop";
            callBadge.textContent = "Sharing Screen";
          }
        } catch {}
        screenImgBusy = false;
      };
      img.onerror = () => { screenImgBusy = false; };
      img.src = b64.startsWith("data:") ? b64 : ("data:image/jpeg;base64," + b64);
    };

    window.onNativeScreenStopped = async () => {
      isScreenSharing = false;
      screenBtn.classList.remove("active");
      screenLbl.textContent = "Share";
      callBadge.textContent = isVideo ? "Picxora Video Call" : "Picxora Voice Call";
      try {
        if (screenStream) {
          screenStream.getTracks().forEach(t => t.stop());
          screenStream = null;
        }
        if (pc && cameraTrack) {
          cameraTrack.enabled = !isCamOff;
          const sender = pc.getSenders().find(s => s.track && s.track.kind === "video");
          if (sender) {
            await sender.replaceTrack(cameraTrack);
            tuneSenderBitrate(sender);
          }
          localVideo.srcObject = localStream;
          localVideo.classList.toggle("back", facingMode === "environment");
          pipWrap.classList.toggle("hidden", isCamOff);
        }
      } catch {}
    };

    screenBtn.onclick = () => {
      if (!isVideo) return;
      if (window.PicxoraCallBridge && window.PicxoraCallBridge.toggleScreenShare) {
        window.PicxoraCallBridge.toggleScreenShare(!isScreenSharing);
      }
    };

    endBtn.onclick = () => {
      try { screenStream && screenStream.getTracks().forEach(t => t.stop()); } catch {}
      try { localStream && localStream.getTracks().forEach(t => t.stop()); } catch {}
      try { pc && pc.close(); } catch {}
      if (window.PicxoraCallBridge) window.PicxoraCallBridge.endCall();
    };

    initCall();
  </script>
</body>
</html>`;
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);

    if (request.method === "OPTIONS") {
      return new Response(null, { headers: corsHeaders() });
    }

    if (url.pathname === "/" && (request.method === "GET" || request.method === "HEAD")) {
      return new Response(request.method === "HEAD" ? null : renderAdminHtml(url.origin, env), {
        headers: { "Content-Type": "text/html; charset=utf-8", "Cache-Control": "no-store" }
      });
    }

    if (url.pathname === "/call" && (request.method === "GET" || request.method === "HEAD")) {
      return new Response(request.method === "HEAD" ? null : renderCallHtml(), {
        headers: { "Content-Type": "text/html; charset=utf-8", "Cache-Control": "no-store" }
      });
    }

    if ((url.pathname === "/" || url.pathname === "/upload") && request.method === "POST") {
      return handlePublicUpload(request, env, url);
    }

    if (url.pathname.startsWith("/media/") && (request.method === "GET" || request.method === "HEAD")) {
      if (!env.MEDIA_BUCKET) return new Response("Bucket missing", { status: 500 });
      const key = decodeURIComponent(url.pathname.slice("/media/".length));
      const obj = await env.MEDIA_BUCKET.get(key);
      if (!obj) return new Response("Not found", { status: 404 });
      const headers = new Headers(corsHeaders());
      obj.writeHttpMetadata(headers);
      headers.set("etag", obj.httpEtag);
      headers.set("Cache-Control", "public, max-age=31536000, immutable");
      return new Response(request.method === "HEAD" ? null : obj.body, { headers });
    }

    if (url.pathname === "/health") {
      return jsonResponse({
        ok: true,
        service: WORKER_DISPLAY_NAME,
        projectId: env?.FIREBASE_PROJECT_ID || DEFAULT_FIREBASE_PROJECT_ID,
        bucketBound: !!env.MEDIA_BUCKET,
        turnConfigured: !!(env?.TURN_KEY_ID && env?.TURN_KEY_SECRET)
      });
    }

    if (url.pathname === "/turn-credentials" && (request.method === "GET" || request.method === "POST")) {
      if (!env?.TURN_KEY_ID || !env?.TURN_KEY_SECRET) {
        return jsonResponse({
          iceServers: [{ urls: ["stun:stun.cloudflare.com:3478", "stun:stun.l.google.com:19302"] }]
        });
      }
      try {
        const cfRes = await fetch(
          `https://rtc.live.cloudflare.com/v1/turn/keys/${encodeURIComponent(env.TURN_KEY_ID)}/credentials/generate-ice-servers`,
          {
            method: "POST",
            headers: {
              "Authorization": `Bearer ${env.TURN_KEY_SECRET}`,
              "Content-Type": "application/json"
            },
            body: JSON.stringify({ ttl: 86400 })
          }
        );
        if (!cfRes.ok) {
          throw new Error(`TURN API HTTP ${cfRes.status}`);
        }
        const data = await cfRes.json();
        return jsonResponse(data);
      } catch (err) {
        return jsonResponse({
          iceServers: [{ urls: ["stun:stun.cloudflare.com:3478", "stun:stun.l.google.com:19302"] }],
          warning: err?.message || "fallback_stun"
        });
      }
    }

    if (url.pathname.startsWith("/api/")) {
      try {
        await verifyFirebaseAdminRequest(request, env);
      } catch (err) {
        return jsonResponse({ error: err.message || "Unauthorized" }, 401);
      }

      if (!env.MEDIA_BUCKET) {
        return jsonResponse({ error: "MEDIA_BUCKET R2 binding not configured" }, 500);
      }

      if (url.pathname === "/api/r2/list" && request.method === "GET") {
        const cursor = url.searchParams.get("cursor") || undefined;
        const listed = await env.MEDIA_BUCKET.list({ limit: 500, cursor });
        const objects = (listed.objects || []).map(o => ({
          key: o.key,
          size: o.size,
          uploaded: o.uploaded
        }));
        return jsonResponse({ ok: true, objects, truncated: listed.truncated, cursor: listed.cursor || null });
      }

      if (url.pathname === "/api/r2/delete" && request.method === "DELETE") {
        const key = url.searchParams.get("key") || "";
        if (!key) return jsonResponse({ error: "Missing key" }, 400);
        await env.MEDIA_BUCKET.delete(key);
        return jsonResponse({ ok: true, deleted: key });
      }

      if (url.pathname === "/api/r2/upload" && request.method === "POST") {
        return handlePublicUpload(request, env, url);
      }

      return jsonResponse({ error: "Not found" }, 404);
    }

    return new Response(`${WORKER_DISPLAY_NAME} Worker`, { status: 404, headers: corsHeaders() });
  }
};
