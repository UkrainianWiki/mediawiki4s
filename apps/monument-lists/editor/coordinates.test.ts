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
    ['-33.860, −151.200', '-33.860', '-151.200'],
    ['–33.860 151.200', '-33.860', '151.200'],
    ['50.123456789, 30.000000149', '50.123457', '30.000000'],
    ['50.4321, 30.53', '50.4321', '30.53'],
    ['50.4 30.5234', '50.4', '30.5234'],
    ['50,4321; 30,5', '50.4321', '30.5']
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
    ['50°27\'00.5"N 30°31\'24.5"E', '50.45014', '30.52347'],
    ['50.4501 N, 30.5234 E', '50.4501', '30.5234'],
    ['N 50,4501 E 30,5234', '50.4501', '30.5234'],
    ['50.4501 пд. ш. 30.5234 зх. д.', '-50.4501', '-30.5234']
  ])('%s', (text, lat, lon) => expect(parseCoordinates(text)).toEqual(at(lat, lon)))
})

describe('an address of a map', () => {
  test.each([
    'https://www.openstreetmap.org/?mlat=50.4501&mlon=30.5234#map=12/49.0000/31.0000',
    'https://www.openstreetmap.org/?mlon=30.5234&mlat=50.4501#map=17/49.0000/31.0000',
    'https://osm.org/?mlat=50.4501&mlon=30.5234',
    'https://www.google.com/maps/place/Mill/@49.0,31.0,15z/data=!3m1!4b1!4m5!3m4!1s0x0:0x0!8m2!3d50.4501!4d30.5234',
    'https://maps.google.com/?q=50.4501,30.5234',
    'https://www.google.com.ua/maps?ll=49.0,31.0&q=50.4501,30.5234',
    'https://www.google.com/maps/search/?api=1&query=50.4501%2C30.5234',
    'https://www.google.com/maps/search/50.4501,+30.5234/@49.0,31.0,17z',
    '//www.google.com/maps/place/50.4501,30.5234/@49.0,31.0,17z'
  ])('names the point: %s', text => expect(parseCoordinates(text)).toEqual(at('50.4501', '30.5234')))

  test.each([
    'https://maps.google.com/?q=loc:50.4501,30.5234',
    'https://maps.google.com/?q=50.4501,30.5234+(Mill)',
    'https://www.google.com/maps?q=loc:50.4501,30.5234+(Old+mill)',
    'https://www.openstreetmap.org/search?lat=50.4501&lon=30.5234#map=12/49.0000/31.0000'
  ])('names it in a marked query: %s', text =>
    expect(parseCoordinates(text)).toEqual(at('50.4501', '30.5234'))
  )

  test('names it in degrees as a place', () => {
    const address =
      'https://www.google.com/maps/place/50%C2%B027\'00.0%22N+30%C2%B031\'24.0%22E/@50.1,30.1'
    expect(parseCoordinates(address)).toEqual(at('50.45000', '30.52333'))
  })

  test.each([
    'https://www.openstreetmap.org/#map=17/50.4501/30.5234',
    'https://www.google.com/maps/@50.4501,30.5234,17z',
    'https://www.google.com/maps?ll=50.4501,30.5234',
    'https://www.google.com/maps/place/Mill/@50.4501,30.5234,15z'
  ])('has only the middle of the map: %s', text => {
    expect(parseCoordinates(text)).toEqual({ ...at('50.4501', '30.5234'), centre: true })
  })

  test.each([
    'https://www.google.com/maps/dir/50.4501,30.5234/49.0,31.0/@49.5,30.7,9z',
    'https://www.google.com/maps/dir/?api=1&origin=50.4501,30.5234&destination=49.0,31.0',
    'https://www.openstreetmap.org/directions?from=50.4501%2C30.5234&to=49.0%2C31.0#map=9/49.5/30.7',
    'https://yandex.ua/maps/?ll=30.5234,50.4501',
    'https://example.org/?q=50.4501,30.5234',
    'https://www.google.com/search?q=50.4501,30.5234'
  ])('is read as no point: %s', text => expect(parseCoordinates(text)).toBeNull())
})

describe('what is not a pair', () => {
  test.each([
    '',
    '50.4501',
    '50,4501',
    '50,30',
    '50 27',
    '25, 27',
    '12 34',
    '44 123',
    '50,45 30',
    '12.05 14.30',
    '45.5, 32.7',
    '50.4501, 30',
    '48° 25°',
    '48°, 25°',
    '50.5°27′N 30°31′E',
    '50°27.5′30″N 30°31′E',
    '-50°27′S 30°31′E',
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
