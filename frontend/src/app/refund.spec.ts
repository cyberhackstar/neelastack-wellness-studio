import {paise} from './refund';
describe('refund amount',()=>{
  it('preserves paise exactly',()=>{
    expect(paise('10.01')).toBe(1001);
    expect(paise(' 999.9 ')).toBe(99990);
    expect(paise('29')).toBe(2900);
  });
  it('rejects rounding, negative values and ambiguous notation',()=>{
    for(const raw of ['1.005','-10','2e3','1,000','NaN','','100000000']) expect(paise(raw)).toBe(0);
  });
});
