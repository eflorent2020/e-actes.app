/**
 * Named types of the API contract, generated from `backend/src/main/resources/static/openapi.yaml`
 * (`npm run api:types` writes `openapi.d.ts`; CI fails when it is stale). Import from here, never from
 * `openapi.d.ts` directly, so a renamed schema breaks in one place.
 */
import type { components } from './openapi';

export type Schemas = components['schemas'];

export type Role = Schemas['Role'];
export type Account = Schemas['Account'];
export type BillingProfile = Schemas['BillingProfile'];
export type BillingRequest = Schemas['BillingRequest'];
export type Problem = Schemas['Problem'];
export type Device = Schemas['Device'];

export type OtpStatus = Schemas['OtpStatus'];
export type OtpCodeRequest = Schemas['OtpCodeRequest'];
export type OtpRecoveryCodes = Schemas['OtpRecoveryCodes'];
