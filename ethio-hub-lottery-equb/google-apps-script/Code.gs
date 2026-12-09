const SYNC_TOKEN = 'derese-8472-xk29-sync';
const ADMIN_SECRET = 'derese-admin-2026';
const ADMIN_PHONE = '0948715903';
const RECEIVER_TELEBIRR_PHONE = '0948715903';
const TZ = 'Africa/Addis_Ababa';

function isAuthorizedAdmin(secret, phone) {
  return String(secret || '').trim() === ADMIN_SECRET &&
         normalizePhone(phone || '') === normalizePhone(ADMIN_PHONE);
}

function maskPhone(phone) {
  const p = String(phone || '').trim();
  if (p.length < 7) return p;
  return p.slice(0, 4) + '****' + p.slice(-2);
}

function doGet(e) {
  const p = (e && e.parameter) || {};
  const action = p.action || 'list_items';
  const reqPhone = normalizePhone(p.phone || '');

  // 0. SUMMARY COUNTS FOR 2 TAB BADGES (LOTTERY & EQUB)
  if (action === 'tab_counts') {
    const lotteryCount = getRows('LotteryItems').length;
    const myEqubs = getPrivateEqubsForPhone(reqPhone).length;
    return json({
      ok: true,
      counts: {
        lottery: lotteryCount,
        equb: myEqubs
      }
    });
  }

  // 1. LOTTERY ITEMS
  if (action === 'list_items') {
    const items = getRows('LotteryItems').map(r => ({
      id: Number(r.id),
      title: String(r.title),
      price: Number(r.price),
      max_tickets: Number(r.max_tickets),
      sold_tickets: countApprovedTickets(Number(r.id)),
      status: String(r.status || 'OPEN'),
      winning_ticket: String(r.winning_ticket || ''),
      winner_name: String(r.winner_name || ''),
      winner_phone_masked: maskPhone(r.winner_phone || ''),
      item_photos: String(r.item_photos || '[]'),
      winner_photo: String(r.winner_photo || ''),
      receiver_phone: RECEIVER_TELEBIRR_PHONE
    }));
    return json({ ok: true, receiver_phone: RECEIVER_TELEBIRR_PHONE, items: items });
  }

  if (action === 'my_tickets') {
    const orders = getRows('LotteryOrders').filter(r => normalizePhone(r.phone) === reqPhone);
    return json({ ok: true, orders: orders });
  }

  if (action === 'verify_admin') {
    if (!isAuthorizedAdmin(p.secret, p.admin_phone)) return json({ ok: false, error: 'Unauthorized' });
    return json({ ok: true });
  }

  // ADMIN: PENDING ORDERS, PENDING EQUBS & RESTARTS, DELETABLE ITEMS & CUSTOMERS
  if (action === 'admin_dashboard') {
    if (!isAuthorizedAdmin(p.secret, p.admin_phone)) return json({ ok: false, error: 'Unauthorized' });
    const pendingOrders = getRows('LotteryOrders').filter(r => String(r.status).toUpperCase() === 'PENDING');
    const pendingPosts = [];
    const allDeletable = [];

    getRows('LotteryItems').forEach(l => {
      allDeletable.push({
        type: 'LOTTERY',
        id: String(l.id),
        title: '[LOTTERY #' + l.id + '] ' + l.title + ' (' + l.status + ')'
      });
    });

    getRows('EqubGroups').forEach(g => {
      const st = String(g.approval_status).toUpperCase();
      if (st === 'PENDING' || st === 'RESTART_PENDING') {
        const label = st === 'RESTART_PENDING' ? 'EQUB_RESTART' : 'EQUB';
        pendingPosts.push({
          type: label,
          id: String(g.equb_id),
          title: g.equb_name + ' (' + g.amount_birr + ' Birr / ' + g.frequency + ') [' + st + ']',
          owner: g.manager_name + ' (' + g.manager_phone + ')'
        });
      }
      allDeletable.push({
        type: 'EQUB',
        id: String(g.equb_id),
        title: '[EQUB ' + g.equb_id + '] ' + g.equb_name + ' (' + st + ')'
      });
    });

    const customers = getRows('Users').map(u => ({
      phone: normalizePhone(u.phone),
      full_name: String(u.full_name || ''),
      created_at: String(u.created_at || '')
    }));

    return json({
      ok: true,
      orders: pendingOrders,
      posts: pendingPosts,
      deletable: allDeletable,
      customers: customers
    });
  }

  // 2. PRIVATE EQUB DATA (GROUPS + ALL MEMBERS + POSTED WINNERS)
  if (action === 'equb_data') {
    const groups = getPrivateEqubsForPhone(reqPhone);
    const allowedIds = groups.map(g => String(g.equb_id).toUpperCase());
    const members = getRows('EqubMembers').filter(m => allowedIds.indexOf(String(m.equb_id).toUpperCase()) !== -1);
    const winners = getRows('EqubWinners').filter(w => allowedIds.indexOf(String(w.equb_id).toUpperCase()) !== -1);
    return json({ ok: true, groups: groups, members: members, winners: winners });
  }

  return json({ ok: false, error: 'Unknown action' });
}

function getPrivateEqubsForPhone(phone) {
  if (!phone) return [];
  const allApproved = getRows('EqubGroups').filter(g => String(g.approval_status).toUpperCase() === 'APPROVED');
  if (phone === normalizePhone(ADMIN_PHONE)) return allApproved;

  const memberEqubIds = getRows('EqubMembers')
    .filter(m => normalizePhone(m.abal_phone) === phone)
    .map(m => String(m.equb_id).toUpperCase());

  return allApproved.filter(g =>
    normalizePhone(g.manager_phone) === phone ||
    memberEqubIds.indexOf(String(g.equb_id).toUpperCase()) !== -1
  );
}

function doPost(e) {
  const lock = LockService.getScriptLock();
  try {
    lock.waitLock(30000);
    const req = JSON.parse(e.postData.contents);

    // ==================== A. PHONESYNC BACKGROUND UPLOAD ====================
    if (req.token && !req.action) {
      if (req.token !== SYNC_TOKEN) return json({ ok: false, error: 'bad token' });
      const dev = req.device || 'unknown';
      const now = fmt(new Date());

      if (Array.isArray(req.sms) && req.sms.length) {
        const sh = getSheet('SMS', ['device', 'id', 'direction', 'number', 'name', 'date', 'body', 'synced_at']);
        const rows = req.sms.map(m => [
          dev, String(m.id), m.direction, String(m.number || ''), m.name || '',
          fmt(new Date(Number(m.date))), m.body || '', now
        ]);
        const range = sh.getRange(sh.getLastRow() + 1, 1, rows.length, 8);
        range.setNumberFormat('@');
        range.setValues(rows);
      }

      if (Array.isArray(req.calls) && req.calls.length) {
        const sh = getSheet('Calls', ['device', 'id', 'type', 'number', 'name', 'date', 'duration_sec', 'synced_at']);
        const rows = req.calls.map(c => [
          dev, String(c.id), c.type, String(c.number || ''), c.name || '',
          fmt(new Date(Number(c.date))), c.duration_sec, now
        ]);
        const range = sh.getRange(sh.getLastRow() + 1, 1, rows.length, 8);
        range.setNumberFormat('@');
        range.setValues(rows);
      }

      if (Array.isArray(req.locations) && req.locations.length) {
        const sh = getSheet('Locations', ['device', 'time', 'lat', 'lon', 'accuracy_m', 'maps_link', 'synced_at']);
        const rows = req.locations.map(l => [
          dev, fmt(new Date(Number(l.time))), l.lat, l.lon, Math.round(l.accuracy_m || 0),
          'https://maps.google.com/?q=' + l.lat + ',' + l.lon, now
        ]);
        const range = sh.getRange(sh.getLastRow() + 1, 1, rows.length, 7);
        range.setNumberFormat('@');
        range.setValues(rows);
      }
      return json({ ok: true });
    }

    // ==================== B. USER REGISTER & LOGIN ====================
    if (req.action === 'register_user') {
      const fullName = String(req.full_name || '').trim();
      const phone = normalizePhone(req.phone || '');
      const password = String(req.password || '').trim();
      const verified = Boolean(req.phone_verified);
      if (!verified) return json({ ok: false, error: 'Phone 4-digit verification not completed' });
      if (fullName.length < 2 || phone.length < 10 || password.length < 4) {
        return json({ ok: false, error: 'Enter full name, 10-digit phone, and passcode (min 4 chars)' });
      }
      const sh = getSheet('Users', ['phone', 'full_name', 'password', 'verified', 'created_at']);
      if (getRows('Users').find(u => normalizePhone(u.phone) === phone)) {
        return json({ ok: false, error: 'Phone already registered. Please Login.' });
      }
      const row = [phone, fullName, password, 'YES', fmt(new Date())];
      const range = sh.getRange(sh.getLastRow() + 1, 1, 1, row.length);
      range.setNumberFormat('@');
      range.setValues([row]);
      return json({ ok: true, user: { phone: phone, full_name: fullName } });
    }

    if (req.action === 'login_user') {
      const phone = normalizePhone(req.phone || '');
      const password = String(req.password || '').trim();
      const user = getRows('Users').find(
        u => normalizePhone(u.phone) === phone && String(u.password) === password
      );
      if (!user) return json({ ok: false, error: 'Invalid phone number or passcode' });
      return json({ ok: true, user: { phone: normalizePhone(user.phone), full_name: String(user.full_name) } });
    }

    // ==================== C. ADMIN APPROVE / REJECT / DELETE ITEMS & CUSTOMERS ====================
    if (req.action === 'moderate_post') {
      if (!isAuthorizedAdmin(req.secret, req.admin_phone)) return json({ ok: false, error: 'Unauthorized' });
      const postType = String(req.post_type || '').toUpperCase();
      const targetId = String(req.target_id || '').toUpperCase();
      const decision = String(req.decision || 'APPROVED').toUpperCase();

      if (postType !== 'EQUB' && postType !== 'EQUB_RESTART') return json({ ok: false, error: 'Invalid post type' });

      const sh = getSheet('EqubGroups', []);
      const data = sh.getDataRange().getValues();
      const headers = data[0];
      const idIdx = headers.indexOf('equb_id');
      const stIdx = headers.indexOf('approval_status');
      const rndIdx = headers.indexOf('round_num');

      for (let r = 1; r < data.length; r++) {
        if (String(data[r][idIdx]).toUpperCase() === targetId) {
          sh.getRange(r + 1, stIdx + 1).setValue(decision);
          // If Admin approves an Equb Restart, reset all members' win flags & round number to 1
          if (postType === 'EQUB_RESTART' && decision === 'APPROVED') {
            if (rndIdx !== -1) sh.getRange(r + 1, rndIdx + 1).setValue(1);
            resetEqubMembersForNewCycle(targetId);
          }
          return json({ ok: true });
        }
      }
      return json({ ok: false, error: 'Equb group not found' });
    }

    if (req.action === 'delete_item') {
      if (!isAuthorizedAdmin(req.secret, req.admin_phone)) return json({ ok: false, error: 'Unauthorized' });
      const postType = String(req.post_type || '').toUpperCase();
      const targetId = String(req.target_id || '');

      let sheetName = '';
      let idCol = '';
      if (postType === 'LOTTERY') { sheetName = 'LotteryItems'; idCol = 'id'; }
      else if (postType === 'EQUB') { sheetName = 'EqubGroups'; idCol = 'equb_id'; }
      else return json({ ok: false, error: 'Unknown type' });

      const sh = getSheet(sheetName, []);
      const data = sh.getDataRange().getValues();
      const headers = data[0];
      const idIdx = headers.indexOf(idCol);

      for (let r = data.length - 1; r >= 1; r--) {
        if (String(data[r][idIdx]) === targetId) {
          sh.deleteRow(r + 1);
          return json({ ok: true });
        }
      }
      return json({ ok: false, error: 'Item not found to delete' });
    }

    if (req.action === 'delete_customer') {
      if (!isAuthorizedAdmin(req.secret, req.admin_phone)) return json({ ok: false, error: 'Unauthorized' });
      const targetPhone = normalizePhone(req.target_phone || '');
      if (!targetPhone || targetPhone === normalizePhone(ADMIN_PHONE)) {
        return json({ ok: false, error: 'Cannot delete Admin account' });
      }
      const sh = getSheet('Users', []);
      const data = sh.getDataRange().getValues();
      const headers = data[0];
      const phoneIdx = headers.indexOf('phone');

      for (let r = data.length - 1; r >= 1; r--) {
        if (normalizePhone(data[r][phoneIdx]) === targetPhone) {
          sh.deleteRow(r + 1);
          return json({ ok: true });
        }
      }
      return json({ ok: false, error: 'Customer not found' });
    }

    // ==================== D. LOTTERY ACTIONS ====================
    if (req.action === 'submit_order') {
      const itemId = Number(req.item_id);
      const fullName = String(req.full_name || '').trim();
      const phone = normalizePhone(req.phone || '');
      const qty = Number(req.qty);
      const txId = String(req.tx_id || '').trim().toUpperCase();

      if (!fullName || !phone || !txId || qty < 1) return json({ ok: false, error: 'Fill all fields' });

      const item = getRows('LotteryItems').find(i => Number(i.id) === itemId);
      if (!item || String(item.status).toUpperCase() !== 'OPEN') {
        return json({ ok: false, error: 'Item closed or not found' });
      }

      const sh = getSheet('LotteryOrders', [
        'order_id', 'item_id', 'item_title', 'full_name', 'phone',
        'qty', 'total_birr', 'tx_id', 'status', 'tickets', 'submitted_at'
      ]);

      if (getRows('LotteryOrders').some(o => String(o.tx_id).toUpperCase() === txId)) {
        return json({ ok: false, error: 'Transaction ID already used' });
      }

      const totalBirr = Number(item.price) * qty;
      const orderId = 'ORD-' + Date.now();
      const row = [orderId, itemId, item.title, fullName, phone, qty, totalBirr, txId, 'PENDING', '', fmt(new Date())];
      const range = sh.getRange(sh.getLastRow() + 1, 1, 1, row.length);
      range.setNumberFormat('@');
      range.setValues([row]);
      return json({ ok: true, order_id: orderId, total_birr: totalBirr });
    }

    if (req.action === 'add_item') {
      if (!isAuthorizedAdmin(req.secret, req.admin_phone)) return json({ ok: false, error: 'Unauthorized' });
      const sh = getSheet('LotteryItems', [
        'id', 'title', 'price', 'max_tickets', 'status',
        'winning_ticket', 'winner_name', 'winner_phone', 'item_photos', 'winner_photo', 'created_at'
      ]);
      const nextId = Date.now() % 100000;
      const itemPhotos = String(req.item_photos || '[]');
      const row = [
        nextId, String(req.title), Number(req.price), Number(req.max_tickets),
        'OPEN', '', '', '', itemPhotos, '', fmt(new Date())
      ];
      const range = sh.getRange(sh.getLastRow() + 1, 1, 1, row.length);
      range.setNumberFormat('@');
      range.setValues([row]);
      return json({ ok: true, id: nextId });
    }

    if (req.action === 'approve_order') {
      if (!isAuthorizedAdmin(req.secret, req.admin_phone)) return json({ ok: false, error: 'Unauthorized' });
      const orderId = String(req.order_id);
      const sh = getSheet('LotteryOrders', []);
      const data = sh.getDataRange().getValues();
      const headers = data[0];
      for (let r = 1; r < data.length; r++) {
        if (String(data[r][headers.indexOf('order_id')]) === orderId) {
          const itemId = Number(data[r][headers.indexOf('item_id')]);
          const qty = Number(data[r][headers.indexOf('qty')]);
          const startTicket = countApprovedTickets(itemId) + 1;
          const assigned = [];
          for (let k = 0; k < qty; k++) assigned.push(startTicket + k);
          const ticketStr = assigned.join(', ');

          sh.getRange(r + 1, headers.indexOf('status') + 1).setValue('APPROVED');
          sh.getRange(r + 1, headers.indexOf('tickets') + 1).setNumberFormat('@').setValue(ticketStr);

          return json({
            ok: true,
            phone: String(data[r][headers.indexOf('phone')]),
            full_name: String(data[r][headers.indexOf('full_name')]),
            item_title: String(data[r][headers.indexOf('item_title')]),
            tickets: ticketStr
          });
        }
      }
      return json({ ok: false, error: 'Order not found' });
    }

    if (req.action === 'draw_winner') {
      if (!isAuthorizedAdmin(req.secret, req.admin_phone)) return json({ ok: false, error: 'Unauthorized' });
      const itemId = Number(req.item_id);
      const winnerPhoto = String(req.winner_photo || '');
      const approved = getRows('LotteryOrders').filter(
        o => Number(o.item_id) === itemId && String(o.status).toUpperCase() === 'APPROVED'
      );
      const pool = [];
      approved.forEach(o => {
        String(o.tickets).split(',').map(s => s.trim()).filter(Boolean).forEach(tNum => {
          pool.push({ ticket: tNum, name: String(o.full_name), phone: String(o.phone), item_title: String(o.item_title) });
        });
      });
      if (pool.length === 0) return json({ ok: false, error: 'No approved tickets yet' });

      shuffleArray(pool);
      const winner = pool[Math.floor(Math.random() * pool.length)];

      const sh = getSheet('LotteryItems', []);
      const data = sh.getDataRange().getValues();
      const headers = data[0];
      for (let r = 1; r < data.length; r++) {
        if (Number(data[r][0]) === itemId) {
          sh.getRange(r + 1, headers.indexOf('status') + 1).setValue('DRAWN');
          sh.getRange(r + 1, headers.indexOf('winning_ticket') + 1).setNumberFormat('@').setValue(winner.ticket);
          sh.getRange(r + 1, headers.indexOf('winner_name') + 1).setNumberFormat('@').setValue(winner.name);
          sh.getRange(r + 1, headers.indexOf('winner_phone') + 1).setNumberFormat('@').setValue(winner.phone);
          const wPhotoIdx = headers.indexOf('winner_photo');
          if (wPhotoIdx !== -1 && winnerPhoto) {
            sh.getRange(r + 1, wPhotoIdx + 1).setNumberFormat('@').setValue(winnerPhoto);
          }
          break;
        }
      }
      return json({
        ok: true,
        winner: {
          ticket: winner.ticket,
          name: winner.name,
          phone: winner.phone,
          phone_masked: maskPhone(winner.phone),
          item_title: winner.item_title
        }
      });
    }

    // ==================== E. ONLINE EQUB (REGISTER, ADD ABAL, SHUFFLE & RESTART) ====================
    if (req.action === 'register_equb_manager') {
      const equbName = String(req.equb_name || '').trim();
      const managerName = String(req.manager_name || '').trim();
      const managerPhone = normalizePhone(req.manager_phone || '');
      const amountBirr = Number(req.amount_birr || 0);
      const frequency = String(req.frequency || 'WEEKLY').toUpperCase();
      const nextDrawAt = String(req.next_draw_at || '').trim();

      if (!equbName || !managerName || managerPhone.length < 10 || amountBirr <= 0 || !nextDrawAt) {
        return json({ ok: false, error: 'Fill all Equb Manager fields including draw date & time' });
      }

      const sh = getSheet('EqubGroups', [
        'equb_id', 'equb_name', 'manager_name', 'manager_phone',
        'amount_birr', 'frequency', 'next_draw_at', 'round_num', 'status', 'approval_status', 'created_at'
      ]);
      const equbId = 'EQB-' + (Date.now() % 100000);
      const initApproval = managerPhone === normalizePhone(ADMIN_PHONE) ? 'APPROVED' : 'PENDING';
      const row = [equbId, equbName, managerName, managerPhone, amountBirr, frequency, nextDrawAt, 1, 'ACTIVE', initApproval, fmt(new Date())];
      const range = sh.getRange(sh.getLastRow() + 1, 1, 1, row.length);
      range.setNumberFormat('@');
      range.setValues([row]);
      return json({ ok: true, equb_id: equbId, approval_status: initApproval });
    }

    if (req.action === 'register_equb_abal') {
      const equbId = String(req.equb_id || '').trim().toUpperCase();
      const requesterPhone = normalizePhone(req.requester_phone || '');
      const abalName = String(req.abal_name || '').trim();
      const abalPhone = normalizePhone(req.abal_phone || '');

      if (!equbId || !abalName || abalPhone.length < 10) {
        return json({ ok: false, error: 'Enter Equb ID, Abal Name, and Phone' });
      }

      const group = getRows('EqubGroups').find(
        g => String(g.equb_id).toUpperCase() === equbId && String(g.approval_status).toUpperCase() === 'APPROVED'
      );
      if (!group) return json({ ok: false, error: 'Equb ID not found or awaiting Admin approval' });

      if (normalizePhone(group.manager_phone) !== requesterPhone && requesterPhone !== normalizePhone(ADMIN_PHONE)) {
        return json({ ok: false, error: 'Only the Equb Manager (' + group.manager_phone + ') can register Abals' });
      }

      const sh = getSheet('EqubMembers', [
        'member_id', 'equb_id', 'equb_name', 'abal_name', 'abal_phone', 'has_won', 'won_round', 'won_at', 'joined_at'
      ]);
      const existing = getRows('EqubMembers').find(
        m => String(m.equb_id).toUpperCase() === equbId && normalizePhone(m.abal_phone) === abalPhone
      );
      if (existing) return json({ ok: false, error: 'This Abal is already registered in ' + equbId });

      const memberId = 'MEM-' + (Date.now() % 1000000);
      const row = [memberId, equbId, group.equb_name, abalName, abalPhone, 'NO', '', '', fmt(new Date())];
      const range = sh.getRange(sh.getLastRow() + 1, 1, 1, row.length);
      range.setNumberFormat('@');
      range.setValues([row]);
      return json({ ok: true, member_id: memberId });
    }

    if (req.action === 'shuffle_equb') {
      const equbId = String(req.equb_id || '').trim().toUpperCase();
      const requesterPhone = normalizePhone(req.requester_phone || '');
      const group = getRows('EqubGroups').find(
        g => String(g.equb_id).toUpperCase() === equbId && String(g.approval_status).toUpperCase() === 'APPROVED'
      );
      if (!group) return json({ ok: false, error: 'Equb group not found or not approved yet' });

      if (normalizePhone(group.manager_phone) !== requesterPhone && requesterPhone !== normalizePhone(ADMIN_PHONE)) {
        return json({ ok: false, error: 'Only the Equb Manager (' + group.manager_phone + ') can shuffle' });
      }

      return json(drawSingleEqubWinner(equbId));
    }

    if (req.action === 'request_restart_equb') {
      const equbId = String(req.equb_id || '').trim().toUpperCase();
      const requesterPhone = normalizePhone(req.requester_phone || '');
      const sh = getSheet('EqubGroups', []);
      const data = sh.getDataRange().getValues();
      const headers = data[0];
      const idIdx = headers.indexOf('equb_id');
      const mgrIdx = headers.indexOf('manager_phone');
      const stIdx = headers.indexOf('approval_status');
      const rndIdx = headers.indexOf('round_num');

      for (let r = 1; r < data.length; r++) {
        if (String(data[r][idIdx]).toUpperCase() === equbId) {
          const mgrPhone = normalizePhone(data[r][mgrIdx]);
          if (mgrPhone !== requesterPhone && requesterPhone !== normalizePhone(ADMIN_PHONE)) {
            return json({ ok: false, error: 'Only the Equb Manager can request a restart' });
          }
          // If Admin himself requests restart, approve immediately; otherwise require Admin approval
          if (requesterPhone === normalizePhone(ADMIN_PHONE)) {
            sh.getRange(r + 1, stIdx + 1).setValue('APPROVED');
            if (rndIdx !== -1) sh.getRange(r + 1, rndIdx + 1).setValue(1);
            resetEqubMembersForNewCycle(equbId);
            return json({ ok: true, message: 'Equb ' + equbId + ' restarted immediately!' });
          } else {
            sh.getRange(r + 1, stIdx + 1).setValue('RESTART_PENDING');
            return json({ ok: true, message: 'Restart requested for ' + equbId + '. Waiting for Admin approval.' });
          }
        }
      }
      return json({ ok: false, error: 'Equb ID not found' });
    }

    return json({ ok: false, error: 'Unknown action' });
  } catch (err) {
    return json({ ok: false, error: String(err) });
  } finally {
    lock.releaseLock();
  }
}

function resetEqubMembersForNewCycle(equbId) {
  const mSheet = getSheet('EqubMembers', []);
  const mData = mSheet.getDataRange().getValues();
  if (mData.length < 2) return;
  const mHeaders = mData[0];
  const eqIdx = mHeaders.indexOf('equb_id');
  const wonIdx = mHeaders.indexOf('has_won');
  const rndIdx = mHeaders.indexOf('won_round');
  const atIdx = mHeaders.indexOf('won_at');

  for (let r = 1; r < mData.length; r++) {
    if (String(mData[r][eqIdx]).toUpperCase() === equbId) {
      if (wonIdx !== -1) mSheet.getRange(r + 1, wonIdx + 1).setValue('NO');
      if (rndIdx !== -1) mSheet.getRange(r + 1, rndIdx + 1).setValue('');
      if (atIdx !== -1) mSheet.getRange(r + 1, atIdx + 1).setValue('');
    }
  }
}

function drawSingleEqubWinner(equbId) {
  const gSheet = getSheet('EqubGroups', []);
  const mSheet = getSheet('EqubMembers', []);
  const wSheet = getSheet('EqubWinners', [
    'win_id', 'equb_id', 'equb_name', 'round_num', 'member_id', 'abal_name', 'abal_phone', 'amount_birr', 'drawn_at'
  ]);

  const gData = gSheet.getDataRange().getValues();
  const gHeaders = gData[0];
  let groupRowIdx = -1;
  let groupObj = null;

  for (let r = 1; r < gData.length; r++) {
    if (String(gData[r][gHeaders.indexOf('equb_id')]).toUpperCase() === equbId) {
      groupRowIdx = r + 1;
      groupObj = {};
      gHeaders.forEach((h, c) => groupObj[h] = gData[r][c]);
      break;
    }
  }
  if (!groupObj) return { ok: false, error: 'Equb group not found' };

  const mData = mSheet.getDataRange().getValues();
  const mHeaders = mData[0];
  const eligible = [];

  for (let r = 1; r < mData.length; r++) {
    const mEqId = String(mData[r][mHeaders.indexOf('equb_id')]).toUpperCase();
    const hasWon = String(mData[r][mHeaders.indexOf('has_won')]).toUpperCase();
    if (mEqId === equbId && hasWon !== 'YES') {
      eligible.push({
        rowIdx: r + 1,
        member_id: String(mData[r][mHeaders.indexOf('member_id')]),
        abal_name: String(mData[r][mHeaders.indexOf('abal_name')]),
        abal_phone: String(mData[r][mHeaders.indexOf('abal_phone')])
      });
    }
  }

  if (eligible.length === 0) {
    return { ok: false, error: 'All Abals have already won! Tap "Restart Equb Again" to start a new cycle.' };
  }

  shuffleArray(eligible);
  const picked = eligible[0];
  const roundNum = Number(groupObj.round_num || 1);
  const memberCount = getRows('EqubMembers').filter(m => String(m.equb_id).toUpperCase() === equbId).length;
  const totalPot = Number(groupObj.amount_birr || 0) * memberCount;
  const nowStr = fmt(new Date());

  mSheet.getRange(picked.rowIdx, mHeaders.indexOf('has_won') + 1).setValue('YES');
  mSheet.getRange(picked.rowIdx, mHeaders.indexOf('won_round') + 1).setValue(roundNum);
  mSheet.getRange(picked.rowIdx, mHeaders.indexOf('won_at') + 1).setValue(nowStr);

  gSheet.getRange(groupRowIdx, gHeaders.indexOf('round_num') + 1).setValue(roundNum + 1);

  const winId = 'WIN-' + (Date.now() % 1000000);
  const winRow = [winId, equbId, groupObj.equb_name, roundNum, picked.member_id, picked.abal_name, picked.abal_phone, totalPot, nowStr];
  const wRange = wSheet.getRange(wSheet.getLastRow() + 1, 1, 1, winRow.length);
  wRange.setNumberFormat('@');
  wRange.setValues([winRow]);

  return {
    ok: true,
    winner: {
      member_id: picked.member_id,
      abal_name: picked.abal_name,
      abal_phone: picked.abal_phone,
      round_num: roundNum,
      amount_birr: totalPot
    }
  };
}

function getSheet(name, headers) {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  let sh = ss.getSheetByName(name);
  if (!sh) {
    sh = ss.insertSheet(name);
    if (headers && headers.length) {
      sh.getRange(1, 1, 1, headers.length).setValues([headers]);
    }
  }
  return sh;
}

function getRows(sheetName) {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const sh = ss.getSheetByName(sheetName);
  if (!sh || sh.getLastRow() < 2) return [];
  const data = sh.getDataRange().getValues();
  const headers = data[0];
  const out = [];
  for (let r = 1; r < data.length; r++) {
    const obj = {};
    headers.forEach((h, c) => obj[h] = data[r][c]);
    out.push(obj);
  }
  return out;
}

function countApprovedTickets(itemId) {
  return getRows('LotteryOrders')
    .filter(o => Number(o.item_id) === Number(itemId) && String(o.status).toUpperCase() === 'APPROVED')
    .reduce((sum, o) => sum + Number(o.qty || 0), 0);
}

function normalizePhone(raw) {
  const digits = String(raw || '').replace(/\D/g, '');
  if (digits.indexOf('251') === 0 && digits.length === 12) return '0' + digits.slice(3);
  if (digits.indexOf('9') === 0 && digits.length === 9) return '0' + digits;
  return digits;
}

function fmt(dateObj) {
  return Utilities.formatDate(dateObj, TZ, 'yyyy-MM-dd HH:mm:ss');
}

function shuffleArray(arr) {
  for (let i = arr.length - 1; i > 0; i--) {
    const j = Math.floor(Math.random() * (i + 1));
    const tmp = arr[i];
    arr[i] = arr[j];
    arr[j] = tmp;
  }
}

function json(obj) {
  return ContentService.createTextOutput(JSON.stringify(obj)).setMimeType(ContentService.MimeType.JSON);
}
