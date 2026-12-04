/* Existing document preparation routes; opening either route never posts a receipt. */
(()=>{const dialog=document.getElementById('session-dialog');if(!dialog)return;let opener;
window.NextAiReceivingStart={open(trigger){opener=trigger?.closest('details.table-command-menu')?.querySelector(':scope>summary')||trigger;dialog.showModal();},manual(){const target=opener?.isConnected?opener:document.querySelector('[data-receiving-start]');dialog.close();window.NextAiManualPackingList?.open([],{opener:target});}};
})();
