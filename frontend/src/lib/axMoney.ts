const wholeWon = new Intl.NumberFormat("ko-KR");

export function formatAxWon(amount: string) {
  return `${wholeWon.format(BigInt(amount))}원`;
}
