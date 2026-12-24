import type { OrderStatus } from '../api/types';

export const ORDER_STATUSES: readonly OrderStatus[] = [
  'PENDING_PAYMENT',
  'PAID',
  'FULFILLED',
  'PAYMENT_FAILED',
  'CANCELLED',
  'REFUNDED',
  'NEEDS_REVIEW',
];

export const STATUS_LABEL: Record<OrderStatus, string> = {
  PENDING_PAYMENT: 'Awaiting payment',
  PAID: 'Paid',
  FULFILLED: 'Fulfilled',
  PAYMENT_FAILED: 'Payment failed',
  CANCELLED: 'Cancelled',
  REFUNDED: 'Refunded',
  NEEDS_REVIEW: 'Needs review',
};

/** Status changes an admin may ask for. The server has the final word and answers 409 otherwise. */
export const NEXT_STATUSES: Record<OrderStatus, readonly OrderStatus[]> = {
  PENDING_PAYMENT: ['CANCELLED'],
  PAID: ['FULFILLED', 'REFUNDED'],
  PAYMENT_FAILED: [],
  FULFILLED: ['REFUNDED'],
  CANCELLED: [],
  REFUNDED: [],
  NEEDS_REVIEW: ['PAID', 'REFUNDED'],
};
