import { describe, expect, test } from 'vitest'

import { parseCoordinates } from './coordinates.ts'

const at = (lat: string, lon: string) => ({ lat, lon })

describe('a pair of numbers', () => {
  test.each([
    ['50.4501, 30.5234', '50.4501', '30.5234'],
    ['50.4501 30.5234', '50.4501', '30.5234'],
    ['50.4501,30.5234', '50.4501', '30.5234'],
    ['50,4501 30,5234', '50.4501', '30.5234'],
    ['50,4501, 30,5234', '50.4501', '30.5234'],
    ['50,4501; 30,5234', '50.4501', '30.5234'],
    ['50.4501; 30.5234', '50.4501', '30.5234'],
    ['  50.4501\t30.5234\n', '50.4501', '30.5234'],
    ['50.4500, 30', '50.4500', '30'],
    ['-33.86, −151.2', '-33.86', '-151.2'],
    ['50.123456789, 30.000000149', '50.123457', '30.000000']
  ])('%s', (text, lat, lon) => expect(parseCoordinates(text)).toEqual(at(lat, lon)))
})

describe('degrees, minutes and seconds', () => {
  test.each([
    ['50°27\'00"N 30°31\'24"E', '50.4500', '30.5233'],
    ['50°27′00″ пн. ш. 30°31′24″ сх. д.', '50.4500', '30.5233'],
    ['50° 27\' 00" пн, 30° 31\' 24" сх', '50.4500', '30.5233'],
    ['N 50°27\' E 30°31\'', '50.45', '30.52'],
    ['30°31\'24"E 50°27\'00"N', '50.4500', '30.5233'],
    ['33°51\'36"S 70°30\'00"W', '-33.8600', '-70.5000'],
    ['33°51′ пд. ш., 70°30′ зх. д.', '-33.85', '-70.50'],
    ['50.4501° N, 30.5234° E', '50.4501', '30.5234'],
    ['50°27\'00.5"N 30°31\'24.5"E', '50.45014', '30.52347']
  ])('%s', (text, lat, lon) => expect(parseCoordinates(text)).toEqual(at(lat, lon)))
})

describe('an address of a map', () => {
  test.each([
    'https://www.openstreetmap.org/#map=17/50.4501/30.5234',
    'https://www.openstreetmap.org/?mlat=50.4501&mlon=30.5234#map=12/49.0000/31.0000',
    'https://www.google.com/maps/@50.4501,30.5234,17z',
    'https://www.google.com/maps/place/Mill/@49.0,31.0,15z/data=!3m1!4b1!4m5!3m4!1s0x0:0x0!8m2!3d50.4501!4d30.5234',
    'https://maps.google.com/?q=50.4501,30.5234',
    'https://www.google.com/maps/search/?api=1&query=50.4501%2C30.5234'
  ])('%s', text => expect(parseCoordinates(text)).toEqual(at('50.4501', '30.5234')))
})

describe('what is not a pair', () => {
  test.each([
    '',
    '50.4501',
    '50,4501',
    '50,30',
    '50,4501,30,5234',
    '50.45, 30.52, 12',
    '91, 30',
    '50, 181',
    '50°61\'N 30°31\'E',
    '50°27\'00"N 30°31\'00"N',
    'house 5, flat 12',
    'https://www.openstreetmap.org/way/99999',
    'https://example.org/?q=mill'
  ])('%s', text => expect(parseCoordinates(text)).toBeNull())
})
