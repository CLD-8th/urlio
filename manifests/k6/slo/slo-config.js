export function required(name) {
  const value = __ENV[name];
  if (!value) throw new Error(`${name} is required`);
  return value;
}

export function baseUrl() {
  const value = required('BASE_URL').replace(/\/$/, '');
  if (!/^https?:\/\/[^/?#@\s]+$/i.test(value)) {
    throw new Error('BASE_URL must be an HTTP(S) origin without a path');
  }
  return value;
}

export function destinationUrl() {
  const value = required('DESTINATION_URL');
  if (!/^https?:\/\/[^/?#@\s]+(?:[/?#][^\s]*)?$/i.test(value)) {
    throw new Error('DESTINATION_URL must be an absolute HTTP(S) URL');
  }
  return value;
}

export function positiveInteger(name, defaultValue) {
  const value = __ENV[name] === undefined ? defaultValue : Number(__ENV[name]);
  if (!Number.isSafeInteger(value) || value <= 0) {
    throw new Error(`${name} must be a positive integer`);
  }
  return value;
}
