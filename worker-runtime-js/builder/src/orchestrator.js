const TIMEOUT_MS = 60_000;

/** Asks the orchestrator for work and hands in the results. */
export class Orchestrator {
  #url;
  #token;
  #builderId;

  constructor({ url, token, builderId }) {
    this.#url = url.replace(/\/+$/, '');
    this.#token = token;
    this.#builderId = builderId;
  }

  /** @returns {Promise<{ versionId: string, sourceCode: string, libraries: Record<string, string> } | null>} */
  async claim() {
    const answer = await this.#post('/v1/runtime/builds/claim', { builderId: this.#builderId, language: 'JAVASCRIPT' });
    return answer.status === 204 ? null : answer.json();
  }

  async finish(versionId, { code, log }) {
    await this.#post(`/v1/runtime/builds/${versionId}/result`, { builderId: this.#builderId, artifact: code ? Buffer.from(code).toString('base64') : null, log });
  }

  async #post(path, body) {
    const answer = await fetch(this.#url + path, {
      method: 'POST', redirect: 'error', signal: AbortSignal.timeout(TIMEOUT_MS), body: JSON.stringify(body),
      headers: { authorization: `Bearer ${this.#token}`, 'content-type': 'application/json', accept: 'application/json' },
    });
    if (!answer.ok) throw new Error(`the orchestrator answered ${answer.status} to ${path}: ${(await answer.text()).slice(0, 500)}`);
    return answer;
  }
}
