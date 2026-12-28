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

export type SiteSession = Schemas['SiteSession'];

// Facturation du compte (CONCEPTION-facturation.md)
export type PublicProduct = Schemas['PublicProduct'];
export type PublicPrice = Schemas['PublicPrice'];
export type AccountProduct = Schemas['AccountProduct'];
export type CheckoutRequest = Schemas['CheckoutRequest'];
export type CheckoutResponse = Schemas['CheckoutResponse'];
export type BillingOrder = Schemas['BillingOrder'];
export type BillingSubscription = Schemas['BillingSubscription'];
export type SubscriptionChange = Schemas['SubscriptionChange'];
export type BillingInvoice = Schemas['BillingInvoice'];
export type Entitlement = Schemas['Entitlement'];

// Assistant IA (CONCEPTION-model-router.md)
export type LlmUsageHistory = Schemas['LlmUsageHistory'];
export type LlmRequestLine = Schemas['LlmRequestLine'];
export type LlmWallet = Schemas['LlmWallet'];
export type LlmApiKey = Schemas['LlmApiKey'];
export type LlmKeyRequest = Schemas['LlmKeyRequest'];
export type LlmKeyCreated = Schemas['LlmKeyCreated'];
export type LlmClientConfig = Schemas['LlmClientConfig'];
