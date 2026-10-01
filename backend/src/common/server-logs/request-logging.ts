import { ArgumentsHost, Catch, ConsoleLogger, HttpException, INestApplication } from '@nestjs/common';
import { BaseExceptionFilter } from '@nestjs/core';
import { LoggedRequest, RequestError, ServerLogService } from './server-logs.service';

/** Puts what went wrong on the request (for the request log), then answers as Nest normally does. */
@Catch()
export class RecordingExceptionFilter extends BaseExceptionFilter {
  catch(exception: unknown, host: ArgumentsHost) {
    const req = host.switchToHttp().getRequest<LoggedRequest | undefined>();
    if (req) req.logError = describe(exception);
    super.catch(exception, host);
  }
}

export function describe(exception: unknown): RequestError {
  if (exception instanceof HttpException) {
    const body = exception.getResponse();
    const message = typeof body === 'string' ? body : (body as { message?: unknown }).message;
    return { message: Array.isArray(message) ? message.join(', ') : String(message ?? exception.message) };
  }
  if (exception instanceof Error) return { message: exception.message, detail: exception.stack };
  return { message: String(exception) };
}

/**
 * The normal console logger, plus warnings and errors saved as server logs (admin panel → Server logs).
 * Request failures are saved with their route by the request log, so Nest's own "ExceptionsHandler"
 * copy is left out.
 */
export class ServerLogger extends ConsoleLogger {
  constructor(private readonly logs: ServerLogService) {
    super();
  }

  error(message: unknown, ...rest: unknown[]) {
    super.error(message, ...rest);
    this.save('error', message, rest);
  }

  warn(message: unknown, ...rest: unknown[]) {
    super.warn(message, ...rest);
    this.save('warn', message, rest);
  }

  private save(level: 'error' | 'warn', message: unknown, rest: unknown[]) {
    const strings = rest.filter((r): r is string => typeof r === 'string');
    const stack = strings.find((s) => s.includes('\n    at '));
    const context = strings.filter((s) => s !== stack).pop() ?? this.context ?? 'Server';
    if (context === 'ExceptionsHandler') return;
    const text = message instanceof Error ? message.message : typeof message === 'string' ? message : JSON.stringify(message);
    this.logs.log(level, context, text, stack ?? (message instanceof Error ? message.stack : undefined));
  }
}

/** Request log, server logs and the filter, for main.ts and the e2e tests alike. */
export function installServerLogs(app: INestApplication) {
  const logs = app.get(ServerLogService);
  app.useLogger(new ServerLogger(logs));
  app.useGlobalFilters(new RecordingExceptionFilter(app.getHttpAdapter()));
  app.use((req: LoggedRequest, res: { statusCode: number; on: (e: string, f: () => void) => void }, next: () => void) => {
    const start = process.hrtime.bigint();
    res.on('finish', () => logs.onRequest(req, res.statusCode, Number(process.hrtime.bigint() - start) / 1e6));
    next();
  });
}
