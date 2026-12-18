/** The error shape as the text of a response body. */
export function errorBody(code: string, message: string): string {
  return `${JSON.stringify({ code, message })}\n`;
}

/** A refusal tus sends to the phone as it is: a status and a body in the error shape. */
export class UploadRejection extends Error {
  readonly body: string;
  constructor(
    readonly status_code: number,
    code: string,
    message: string,
  ) {
    super(message);
    this.body = errorBody(code, message);
  }
}
