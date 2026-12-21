export type Id = string;
export interface Page<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}
export interface User {
  id: Id;
  username: string;
  displayName: string;
  roles: string[];
}
export interface Category {
  id: Id;
  name: string;
  children: Category[];
}
export interface Photo {
  id: Id;
  imageUrl?: string;
  previewUrl?: string;
  url?: string;
  cover: boolean;
  sortOrder: number;
}
export interface Product {
  pricing?: {
    spaceId?: string;
    membersOnly?: boolean;
    graduationUntil?: string;
    deliveryMode?: string;
    negotiable: boolean;
    bundleOffer: boolean;
    minOffer?: number;
    offerNote?: string;
    tradeVersion: number;
  };
  negotiable?: boolean;
  bundleOffer?: boolean;
  tradeVersion?: number;
  id: Id;
  title: string;
  description?: string;
  descriptionSummary?: string;
  price: number;
  intentType?: string;
  exchangeTerms?: string;
  conditionCode: string;
  locationText: string;
  provinceCode?: string;
  cityCode?: string;
  districtCode?: string;
  categoryId?: Id;
  categoryName?: string;
  category?: { id: Id; name: string };
  seller?: { id: Id; displayName: string };
  sellerCompletedCount?: number;
  sellerAverageRating?: number | null;
  sellerPositiveRate?: number | null;
  auditStatus?: string;
  listingStatus?: string;
  availability: string;
  images?: Photo[];
  coverImageUrl?: string;
  coverPreviewUrl?: string;
  updatedAt?: string;
  createdAt?: string;
  defects?: string;
  usageDescription?: string;
  repairHistory?: string;
  submitted?: boolean;
}
export interface Reservation {
  id: Id;
  productId: Id;
  buyerId: Id;
  sellerId: Id;
  buyerDisplayName: string;
  sellerDisplayName: string;
  status: string;
  productTitle: string;
  productPrice: number;
  createdAt: string;
  respondByAt: string;
}
export interface ReservationDetail {
  summary: Reservation;
  requestMessage?: string;
  responseMessage?: string;
  closeReason?: string;
  snapshot: {
    title: string;
    description: string;
    price: number;
    intentType?: string;
    exchangeTerms?: string;
    conditionCode: string;
    locationText: string;
    images: Photo[];
    capturedAt: string;
  };
}
export interface Arrangement {
  id: Id;
  versionNo: number;
  status: string;
  tradeMethod: string;
  handoverAt: string | null;
  handoverEndAt: string | null;
  handoverLocation: string | null;
  shippingAddress: string | null;
  contactNote: string | null;
  importantTerms: string | null;
  notes: string | null;
  createdBy: Id;
  buyerConfirmedAt: string | null;
  sellerConfirmedAt: string | null;
  keyChange: boolean;
  rejectionReason: string | null;
}
export interface Cancellation {
  id: Id;
  reservationId: Id;
  requestedBy: Id;
  status: string;
  requestReason: string;
  deadlineAt: string | null;
  escalatedAt: string | null;
  noticeSentAt: string | null;
}
export interface Completion {
  reservationStatus: string;
  productStatus: string;
  confirmationContext: string | null;
  buyerConfirmedAt: string | null;
  sellerConfirmedAt: string | null;
  canConfirm: boolean;
  blockReason: string | null;
}
export interface Review {
  id: Id;
  reservationId: Id;
  reviewerId: Id;
  revieweeId: Id;
  rating: number;
  content: string | null;
  createdAt: string;
}
export interface RatingSummary {
  totalCount: number;
  averageRating: number | null;
  oneStarCount: number;
  twoStarCount: number;
  threeStarCount: number;
  fourStarCount: number;
  fiveStarCount: number;
}
export interface Notice {
  id: Id;
  notificationType: string;
  title: string;
  content: string;
  businessType: string;
  businessId: Id | null;
  deliveryStatus: string;
  readAt: string | null;
  sentAt: string | null;
  createdAt: string;
}
export interface AuditRecord {
  id: Id;
  auditRound: number;
  decision: string;
  note: string;
  auditorDisplayName: string;
  decidedAt: string;
}
export interface AuditHistory {
  submitted: boolean;
  history: AuditRecord[];
  auditStatus: string;
  listingStatus: string;
}
