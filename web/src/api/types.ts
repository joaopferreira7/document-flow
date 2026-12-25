/** Só os campos que as telas usam. O contrato completo está no OpenAPI da API. */

export type Role = 'OWNER' | 'ADMIN' | 'ANALYST' | 'VIEWER'
export type Severity = 'CRITICAL' | 'HIGH' | 'MEDIUM' | 'LOW'
export type FindingStatus = 'OPEN' | 'ACKNOWLEDGED' | 'DISMISSED' | 'RESOLVED'
export type DocumentStatus = 'QUEUED' | 'PROCESSING' | 'PROCESSED' | 'REJECTED' | 'FAILED'
export type CsvType = 'PURCHASE_ORDER_CSV' | 'PAYMENT_CSV'
export type DocumentType = 'NFE' | 'NFE_CANCELLATION' | 'DANFE_PDF' | CsvType

export interface Organization {
  id: string
  name: string
  role: Role
}

export interface AuthResult {
  accessToken: string
  organization: Organization
}

export interface Page<T> {
  content: T[]
  page: number
  size: number
  totalElements: number
  totalPages: number
}

export interface Finding {
  id: string
  ruleCode: string
  severity: Severity
  status: FindingStatus
  companyId: string | null
  invoiceId: string | null
  purchaseOrderId: string | null
  paymentId: string | null
  documentId: string | null
  expectedValue: string
  actualValue: string
  details: Record<string, string>
  version: number
  createdAt: string
}

export interface FindingEvent {
  action: 'OPENED' | 'UPDATED' | 'REOPENED' | 'RESOLVED' | 'ACKNOWLEDGED' | 'DISMISSED'
  /** Nulo quando foi a conferência. */
  actorUserId: string | null
  comment: string | null
  occurredAt: string
}

export interface FindingHistory {
  finding: Finding
  events: FindingEvent[]
}

export interface Member {
  userId: string
  fullName: string
}

export interface Supplier {
  id: string
  taxId: string
  taxIdFormatted: string
  legalName: string
}

export interface OrderItem {
  id: string
  lineNumber: number
  itemCode: string
  description: string
  unit: string
  quantity: number
  unitPrice: number
  totalAmount: number
}

export interface OrderSummary {
  id: string
  orderNumber: string
  issueDate: string
  expectedDeliveryDate: string | null
  totalAmount: number
  supplier: Supplier
  documentId: string
}

export interface Order extends OrderSummary {
  items: OrderItem[]
}

export interface InvoiceItem {
  id: string
  lineNumber: number
  supplierCode: string
  description: string
  unit: string
  quantity: number
  unitPrice: number
  totalAmount: number
  discountAmount: number
  inProductsTotal: boolean
}

export interface InvoiceSummary {
  id: string
  accessKey: string
  number: number
  status: 'ACTIVE' | 'CANCELLED'
  totalAmount: number
  supplier: Supplier
  documentId: string
}

export interface Invoice extends InvoiceSummary {
  items: InvoiceItem[]
  installments: { number: string; dueDate: string | null; amount: number }[]
}

export interface Payment {
  id: string
  externalReference: string
  paymentDate: string
  amount: number
  invoiceAccessKey: string | null
  invoiceNumber: number | null
  companyId: string
  supplier: Supplier
  documentId: string
}

export interface OrderLink {
  id: string
  invoiceId: string
  purchaseOrderId: string
}

export interface ItemLink {
  id: string
  invoiceId: string
  purchaseOrderId: string
  invoiceItemId: string
  purchaseOrderItemId: string
}

export interface PaymentLink {
  id: string
  paymentId: string
  invoiceId: string
  allocatedAmount: number
}

export interface DocumentFile {
  id: string
  type: DocumentType
  status: DocumentStatus
  statusReason: string | null
  originalFilename: string
  relatedAccessKey: string | null
  createdAt: string
}

export interface DocumentIssue {
  code: string
  lineNumber: number | null
  message: string
}

export interface Run {
  id: string
  status: 'PENDING' | 'SUCCEEDED' | 'FAILED'
  finishedAt: string | null
}

export interface Summary {
  total: number
  bySeverity: { severity: Severity; total: number }[]
}
