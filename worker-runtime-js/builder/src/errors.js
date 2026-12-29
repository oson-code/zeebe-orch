/** The author of a worker has to change something. The message is shown to them. */
export class BuildFailedError extends Error {
  constructor(message) {
    super(message);
    this.name = 'BuildFailedError';
  }
}
