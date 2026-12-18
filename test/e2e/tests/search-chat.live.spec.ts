import { expect, test, type APIRequestContext } from "@playwright/test";
import { createHmac } from "node:crypto";

const BASE_URL = (process.env.BASE_URL ?? "http://127.0.0.1:8080").replace(/\/$/, "");
const SECRET = process.env.SYNANTON_JWT_SECRET ?? "local-real-demo-secret-at-least-32-bytes";
const TENANT = process.env.SEARCH_CHAT_TENANT ?? "local-real-demo";
const SOURCE = `search-chat-live-${Date.now()}`;
const MARKER = `searchmarker${Date.now()}`;

function base64url(value: string | Buffer): string {
  const buffer = typeof value === "string" ? Buffer.from(value) : value;
  return buffer.toString("base64url");
}

function token(): string {
  const header = base64url(JSON.stringify({ alg: "HS256", typ: "JWT" }));
  const payload = base64url(JSON.stringify({
    sub: "search-chat-live",
    tenant_id: TENANT,
    exp: Math.floor(Date.now() / 1000) + 3600,
  }));
  const signature = createHmac("sha256", SECRET).update(`${header}.${payload}`).digest();
  return `${header}.${payload}.${base64url(signature)}`;
}

function authHeaders(): Record<string, string> {
  return { Authorization: `Bearer ${token()}` };
}

async function uploadSearchableDocument(request: APIRequestContext): Promise<string> {
  const sourceResponse = await request.post(`${BASE_URL}/synflux/v1/sources`, {
    headers: authHeaders(),
    data: {
      source_id: SOURCE,
      connector_id: "upload",
      connector_type: "upload",
      source_endpoint: "",
      capability_flags: [],
    },
  });
  expect(sourceResponse.status(), await sourceResponse.text()).toBe(201);

  const uploadResponse = await request.post(`${BASE_URL}/synflux/v1/ingestion-runs`, {
    headers: {
      ...authHeaders(),
      "Idempotency-Key": `search-chat-live-${SOURCE}`,
    },
    multipart: {
      connector_id: "upload",
      source_id: SOURCE,
      resource_id: "search-chat-live.txt",
      file: {
        name: "search-chat-live.txt",
        mimeType: "text/plain",
        buffer: Buffer.from(
          `# Search Chat Live\n\n${MARKER} Halcyon-7 requires a helium leak check.`,
        ),
      },
    },
  });
  expect(uploadResponse.status(), await uploadResponse.text()).toBe(202);
  const versionsResponse = await request.get(
    `${BASE_URL}/synflux/v1/sources/${encodeURIComponent(SOURCE)}/versions`,
    { headers: authHeaders() },
  );
  expect(versionsResponse.status(), await versionsResponse.text()).toBe(200);
  const versions = await versionsResponse.json();
  expect(versions, "packaged ingress must return the uploaded source version").toHaveLength(1);
  return versions[0].version_id as string;
}

async function waitForSearchableDocument(
  request: APIRequestContext,
  versionId: string,
): Promise<Record<string, unknown>> {
  const deadline = Date.now() + 300_000;
  let lastResponse = "";
  while (Date.now() < deadline) {
    const searchResponse = await request.post(`${BASE_URL}/synquest/v1/search`, {
      headers: authHeaders(),
      data: { query: MARKER },
    });
    lastResponse = `${searchResponse.status()} ${await searchResponse.text()}`;
    if (searchResponse.ok()) {
      const page = await searchResponse.json();
      const hit = (page.results ?? []).find(
        (candidate: Record<string, unknown>) => candidate.document_id === versionId,
      );
      if (hit) return hit;
    }
    await new Promise((resolve) => setTimeout(resolve, 2_000));
  }
  throw new Error(`document did not become searchable within 300s; last=${lastResponse}`);
}

test("packaged SPA Chat search uses verified ingress and renders provenance context", async ({
  page,
  request,
}) => {
  const versionId = await uploadSearchableDocument(request);
  const expected = await waitForSearchableDocument(request, versionId);
  expect(expected.document_id).toBe(versionId);
  if (expected.generation_id !== undefined) {
    expect(typeof expected.generation_id).toBe("string");
    expect(["ACTIVE", "STAGED"]).toContain(expected.promotion_state);
  }

  const session = {
    username: "search-chat-live",
    tenantId: TENANT,
    token: token(),
    uid: 1,
    gids: [],
    exp: Math.floor(Date.now() / 1000) + 3600,
  };
  await page.addInitScript((value) => {
    sessionStorage.setItem("syntology-auth", JSON.stringify(value));
  }, session);

  await page.goto("/chat");
  await expect(page.getByRole("heading", { name: "Synanton Search" })).toBeVisible();
  await page.getByPlaceholder("Ask the corpus…").fill(MARKER);
  const searchResponse = page.waitForResponse(
    (response) => response.url().endsWith("/synquest/v1/search")
      && response.request().method() === "POST",
  );
  await page.getByRole("button", { name: "Search" }).click();
  const response = await searchResponse;
  expect(response.status()).toBe(200);
  expect(response.url()).toBe(`${BASE_URL}/synquest/v1/search`);
  expect(response.request().headers().authorization).toBe(`Bearer ${session.token}`);
  expect(response.request().postDataJSON()).toEqual({ query: MARKER });

  await expect(page.getByText(MARKER)).toBeVisible();
  await expect(page.getByText(`document ${versionId}`)).toBeVisible();
  if (expected.generation_id !== undefined) {
    await expect(page.getByText(`generation ${String(expected.generation_id)}`)).toBeVisible();
    await expect(page.getByText(`promotion ${String(expected.promotion_state)}`)).toBeVisible();
  }
});
