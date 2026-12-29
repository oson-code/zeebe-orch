import { addHours, formatISO } from 'date-fns';

const IN_STOCK = 100;

export default async function (job, ctx) {
  const { sku, quantity } = job.variables.reserveRequest;
  if (quantity > IN_STOCK) {
    const message = `There are only ${IN_STOCK} of ${sku}`;
    throw new BpmnError('OUT_OF_STOCK', message, { errorCode: 'OUT_OF_STOCK', errorMessage: message });
  }
  return { reservation: { sku, place: `shelf ${sku.toUpperCase()}`, until: formatISO(addHours(new Date(), 24)) } };
}
