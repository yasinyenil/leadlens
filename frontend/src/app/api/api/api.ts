export * from './auth-controller.service';
import { AuthControllerService } from './auth-controller.service';
export * from './auth-controller.serviceInterface';
export * from './system-llm-controller.service';
import { SystemLlmControllerService } from './system-llm-controller.service';
export * from './system-llm-controller.serviceInterface';
export const APIS = [AuthControllerService, SystemLlmControllerService];
